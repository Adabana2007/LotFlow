package com.lotflow.service.impl;

import com.lotflow.common.AfterCommit;
import com.lotflow.common.BusinessException;
import com.lotflow.common.ResultCode;
import com.lotflow.dto.ReviewDecisionDTO;
import com.lotflow.entity.AuditLogDO;
import com.lotflow.entity.ListingDO;
import com.lotflow.entity.ListingReviewDO;
import com.lotflow.entity.enums.DomainEnums.ListingStatus;
import com.lotflow.entity.enums.DomainEnums.ReviewDecisionSource;
import com.lotflow.entity.enums.DomainEnums.ReviewDecisionValue;
import com.lotflow.entity.enums.DomainEnums.ReviewStatus;
import com.lotflow.entity.enums.DomainEnums.RiskLevel;
import com.lotflow.mapper.AuditLogMapper;
import com.lotflow.mapper.ListingMapper;
import com.lotflow.mapper.ListingReviewMapper;
import com.lotflow.mapper.UserMapper;
import com.lotflow.service.AuctionScheduleService;
import com.lotflow.service.OutboxService;
import com.lotflow.service.ReviewService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 商品人工终审与平台确定性低风险策略服务。
 *
 * @author LotFlow
 * @date 2026/12/09
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ReviewServiceImpl implements ReviewService {

    private static final Set<ReviewStatus> PENDING_REVIEW_STATES = Set.of(
            ReviewStatus.PENDING_AI, ReviewStatus.MANUAL_PENDING);

    private final ListingMapper listingMapper;
    private final ListingReviewMapper listingReviewMapper;
    private final UserMapper userMapper;
    private final AuditLogMapper auditLogMapper;
    private final OutboxService outboxService;
    private final AuctionScheduleService auctionScheduleService;

    @PreAuthorize("hasAnyRole('REVIEWER','ADMIN')")
    @Transactional(rollbackFor = Exception.class)
    @Override
    public void decide(long reviewerId, long listingId, ReviewDecisionDTO request) {
        // 先锁商品主行再锁审核记录，防止并发审核员提交相反终审结论。
        ListingDO listing = listingMapper.selectByIdForUpdate(listingId);
        if (listing == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "审核任务不存在");
        }
        ListingReviewDO review = listingReviewMapper.selectLatestForUpdate(listingId);
        if (listing.getStatus() != ListingStatus.PENDING_REVIEW
                || review == null
                || !PENDING_REVIEW_STATES.contains(review.getReviewStatus())) {
            throw new BusinessException(ResultCode.CONFLICT, "审核任务已完成");
        }
        applyDecision(listing, review, request.decision(), request.reason(), reviewerId,
                ReviewDecisionSource.HUMAN);
    }

    /** AI 只写风险证据并推进人工待审；最终结论仍由人工或显式平台策略产生。 */
    @Transactional(rollbackFor = Exception.class)
    @Override
    public void applyAiRisk(long listingId, long reviewGeneration, RiskLevel riskLevel,
                            String evidence, boolean policyAutoApprovalEligible) {
        ListingDO listing = listingMapper.selectByIdForUpdate(listingId);
        if (listing == null || listing.getStatus() != ListingStatus.PENDING_REVIEW) {
            return;
        }
        ListingReviewDO review = listingReviewMapper.selectByListingAndGenerationForUpdate(
                listingId, reviewGeneration);
        if (review == null
                || !Objects.equals(listing.getCurrentReviewId(), review.getId())
                || !PENDING_REVIEW_STATES.contains(review.getReviewStatus())) {
            // generation 不匹配说明卖家已重新提交，旧模型结果不能覆盖新内容。
            return;
        }
        review.setRiskLevel(riskLevel);
        review.setReviewEvidence(evidence);
        review.setReviewStatus(ReviewStatus.MANUAL_PENDING);

        boolean automaticApproval = !Boolean.TRUE.equals(review.getManualRequired())
                && riskLevel == RiskLevel.LOW && policyAutoApprovalEligible;
        if (automaticApproval) {
            // 自动通过由平台确定性策略执行，不能表述为 AI 决定通过。
            applyDecision(listing, review, ReviewDecisionValue.APPROVED,
                    "系统策略：非新卖家、规则无命中、AI风险标签为低风险",
                    null, ReviewDecisionSource.SYSTEM_POLICY);
            return;
        }
        listingReviewMapper.updateById(review);
        outboxService.append("listing.ai-review-completed", "listing", listingId,
                Map.of("listingId", listingId, "riskLevel", riskLevel.name()));
    }

    private void applyDecision(ListingDO listing, ListingReviewDO review,
                               ReviewDecisionValue decision, String reason,
                               Long reviewerId, ReviewDecisionSource source) {
        if (listing.getStatus() != ListingStatus.PENDING_REVIEW
                || !PENDING_REVIEW_STATES.contains(review.getReviewStatus())) {
            throw new BusinessException(ResultCode.CONFLICT, "商品不在待审核状态");
        }
        String before = listing.getStatus().name();
        review.setDecision(decision);
        review.setDecisionSource(source);
        review.setReviewerId(reviewerId);
        review.setReviewedAt(OffsetDateTime.now(ZoneOffset.UTC));
        applyStatuses(listing, review, decision, reason);
        listingReviewMapper.updateById(review);
        listingMapper.updateById(listing);

        writeAudit(listing, before, decision, reason, reviewerId);
        if (decision == ReviewDecisionValue.APPROVED) {
            incrementSellerReviewCount(listing.getSellerId());
            outboxService.append("listing.approved", "listing", listing.getId(),
                    Map.of("listingId", listing.getId(),
                            "reviewGeneration", review.getGenerationNo()));
            long sellerId = listing.getSellerId();
            long listingId = listing.getId();
            // 审核通过事务提交后再尝试自动排期冻结卖家保证金；若余额不足或原计划时间已过，商品安全停留在 APPROVED 供卖家手动排期。
            AfterCommit.run(() -> tryAutoSchedule(sellerId, listingId));
        }
        outboxService.append("review.decided", "listing", listing.getId(),
                Map.of("decision", decision.name(), "source", source.name()));
    }

    private void tryAutoSchedule(long sellerId, long listingId) {
        try {
            long auctionId = auctionScheduleService.schedule(sellerId, listingId, null);
            log.info("auto-scheduled auction after review approval, listingId={}, auctionId={}",
                    listingId, auctionId);
        } catch (BusinessException exception) {
            log.info("auto-schedule deferred after review approval, listingId={}, reason={}",
                    listingId, exception.getMessage());
        } catch (RuntimeException exception) {
            log.warn("auto-schedule failed unexpectedly after review approval, listingId={}",
                    listingId, exception);
        }
    }

    private void applyStatuses(ListingDO listing, ListingReviewDO review,
                               ReviewDecisionValue decision, String reason) {
        if (decision == ReviewDecisionValue.APPROVED) {
            listing.setStatus(ListingStatus.APPROVED);
            listing.setRejectionReason(null);
            review.setReviewStatus(review.getDecisionSource() == ReviewDecisionSource.HUMAN
                    ? ReviewStatus.APPROVED_BY_HUMAN
                    : ReviewStatus.APPROVED_BY_SYSTEM_POLICY);
            return;
        }
        listing.setRejectionReason(reason);
        review.setRejectionReason(reason);
        if (decision == ReviewDecisionValue.CHANGES_REQUIRED) {
            listing.setStatus(ListingStatus.CHANGES_REQUIRED);
            review.setReviewStatus(ReviewStatus.CHANGES_REQUIRED);
            return;
        }
        listing.setStatus(ListingStatus.REJECTED);
        review.setReviewStatus(ReviewStatus.REJECTED);
    }

    private void incrementSellerReviewCount(long sellerId) {
        // 完成审核数决定新卖家是否退出强制人工队列，必须用数据库原子递增防止并发审核丢失计数。
        if (userMapper.incrementCompletedReviewCount(sellerId) == 0) {
            throw new BusinessException(ResultCode.NOT_FOUND, "卖家账号不存在");
        }
    }

    private void writeAudit(ListingDO listing, String before, ReviewDecisionValue decision,
                            String reason, Long reviewerId) {
        AuditLogDO audit = new AuditLogDO();
        audit.setActorId(reviewerId);
        audit.setAction("LISTING_REVIEW_" + decision.name());
        audit.setResourceType("LISTING");
        audit.setResourceId(listing.getId());
        audit.setBeforeState(before);
        audit.setAfterState(listing.getStatus().name());
        audit.setReason(reason);
        auditLogMapper.insert(audit);
    }
}
