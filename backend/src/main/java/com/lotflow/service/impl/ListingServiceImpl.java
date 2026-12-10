package com.lotflow.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.lotflow.common.BusinessException;
import com.lotflow.common.CursorPageVO;
import com.lotflow.common.ResultCode;
import com.lotflow.dto.CreateListingDTO;
import com.lotflow.dto.ListingImageDTO;
import com.lotflow.entity.ListingDO;
import com.lotflow.entity.ListingImageDO;
import com.lotflow.entity.ListingReviewDO;
import com.lotflow.entity.UserDO;
import com.lotflow.entity.enums.DomainEnums.ListingStatus;
import com.lotflow.entity.enums.DomainEnums.ReviewStatus;
import com.lotflow.mapper.DatabaseTimeMapper;
import com.lotflow.mapper.ListingMapper;
import com.lotflow.mapper.ListingReviewMapper;
import com.lotflow.mapper.UserMapper;
import com.lotflow.service.AiTaskService;
import com.lotflow.service.ListingService;
import com.lotflow.service.MediaStorageService;
import com.lotflow.service.OutboxService;
import com.lotflow.service.PersonalWorkspaceService;
import com.lotflow.vo.ListingVO;
import com.lotflow.vo.SellerListingImageVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 商品从草稿、图片快照到独立提审记录与 AI 审核触发的业务状态编排。
 *
 * @author LotFlow
 * @date 2026/12/09
 */
@Service
@RequiredArgsConstructor
public class ListingServiceImpl implements ListingService {

    private static final Set<String> IMAGE_TYPES = Set.of("image/jpeg", "image/png", "image/webp");
    private static final Set<String> CATEGORY_CODES = Set.of(
            "PHONE_PC", "DIGITAL_AUDIO", "TOYS_CARDS", "FASHION_BAG",
            "WATCH_JEWELRY", "HOME_APPLIANCE", "SPORTS_MUSIC", "ART_COLLECTIBLE", "OTHER");
    private static final Set<String> CONDITION_CODES = Set.of(
            "NEW", "LIKE_NEW", "GOOD", "FAIR", "POOR", "FOR_PARTS");
    private static final Set<ListingStatus> PUBLIC_STATUSES = Set.of(
            ListingStatus.SCHEDULED, ListingStatus.AUCTION_LIVE,
            ListingStatus.SECKILL, ListingStatus.SHOP);

    private final ListingMapper listingMapper;
    private final ListingReviewMapper listingReviewMapper;
    private final ListingImageJsonCodec imageCodec;
    private final UserMapper userMapper;
    private final DatabaseTimeMapper timeMapper;
    private final OutboxService outboxService;
    private final AiTaskService aiTaskService;
    private final MediaStorageService mediaStorageService;
    private final PersonalWorkspaceService personalWorkspaceService;

    @Transactional(rollbackFor = Exception.class)
    @Override
    public long createDraft(long sellerId, CreateListingDTO request) {
        BigDecimal startPrice = parseMoney(request.startPrice());
        validateCodes(request.categoryCode(), request.conditionCode());
        OffsetDateTime now = timeMapper.now();
        if (startPrice.signum() <= 0) {
            throw new BusinessException(ResultCode.INVALID_ARGUMENT, "起拍价必须大于零");
        }
        validateScheduledStart(request.scheduledStart(), now);
        BigDecimal seckillPrice = parseOptionalMoney(request.seckillPrice());
        BigDecimal shopPrice = parseOptionalMoney(request.shopPrice());
        validateDowngrade(request.autoDowngrade(), startPrice, seckillPrice, shopPrice);

        ListingDO listing = buildDraft(sellerId, request, startPrice, seckillPrice, shopPrice);
        listingMapper.insert(listing);
        return listing.getId();
    }

    @Transactional(rollbackFor = Exception.class)
    @Override
    public long addImage(long sellerId, long listingId, ListingImageDTO request, String etag) {
        ListingDO listing = listingMapper.selectByIdForUpdate(listingId);
        requireOwner(listing, sellerId);
        requireEditable(listing);
        if (!IMAGE_TYPES.contains(request.contentType())) {
            throw new BusinessException(ResultCode.INVALID_ARGUMENT, "图片类型不合法");
        }

        ListingImageDO image = new ListingImageDO();
        // 图片 ID 由独立数据库序列分配，元数据仍随商品 JSON 快照整体更新。
        image.setId(listingMapper.nextImageId());
        image.setObjectKey(request.objectKey());
        image.setContentType(request.contentType());
        image.setSizeBytes(request.sizeBytes());
        image.setSortOrder(request.sortOrder());
        image.setEtag(etag);
        imageCodec.append(listing, image);
        listingMapper.updateById(listing);
        return image.getId();
    }

    @Transactional(rollbackFor = Exception.class)
    @Override
    public void updateDraft(long sellerId, long listingId, long expectedVersion,
                            CreateListingDTO request) {
        ListingDO listing = listingMapper.selectByIdForUpdate(listingId);
        requireOwner(listing, sellerId);
        requireEditable(listing);
        if (listing.getVersion() == null || listing.getVersion() != expectedVersion) {
            // If-Match 对应商品 version；过期页面不能覆盖另一设备刚保存的内容。
            throw new BusinessException(ResultCode.CONFLICT, "商品已在其他页面更新，请刷新后重试");
        }
        BigDecimal startPrice = parseMoney(request.startPrice());
        validateCodes(request.categoryCode(), request.conditionCode());
        if (startPrice.signum() <= 0) {
            throw new BusinessException(ResultCode.INVALID_ARGUMENT, "起拍价必须大于零");
        }
        validateScheduledStart(request.scheduledStart(), timeMapper.now());
        BigDecimal seckillPrice = parseOptionalMoney(request.seckillPrice());
        BigDecimal shopPrice = parseOptionalMoney(request.shopPrice());
        validateDowngrade(request.autoDowngrade(), startPrice, seckillPrice, shopPrice);

        listing.setTitle(request.title().trim());
        listing.setDescription(request.description().trim());
        listing.setCategoryCode(request.categoryCode().trim());
        listing.setConditionCode(request.conditionCode().trim());
        listing.setDefects(request.defects());
        listing.setStartPrice(startPrice);
        listing.setDurationHours(request.durationHours());
        listing.setScheduledStart(request.scheduledStart());
        listing.setAutoDowngrade(request.autoDowngrade());
        listing.setSeckillPrice(seckillPrice);
        listing.setShopPrice(shopPrice);
        listing.setChatEnabled(request.chatEnabled());
        listing.setVersion(expectedVersion);
        if (listingMapper.updateById(listing) != 1) {
            throw new BusinessException(ResultCode.CONFLICT, "商品已在其他页面更新，请刷新后重试");
        }
    }

    @Transactional(readOnly = true)
    @Override
    public List<SellerListingImageVO> listImages(long sellerId, long listingId) {
        ListingDO listing = listingMapper.selectById(listingId);
        requireOwner(listing, sellerId);
        return imageCodec.read(listing).stream()
                .map(image -> {
                    var url = mediaStorageService.readUrl(sellerId, listingId, image.getId());
                    return new SellerListingImageVO(Long.toString(image.getId()),
                            image.getSortOrder() == null ? 0 : image.getSortOrder(),
                            image.getSizeBytes() == null ? 0L : image.getSizeBytes(),
                            image.getContentType(), url.url(), url.expiresAt());
                })
                .toList();
    }

    @Transactional(rollbackFor = Exception.class)
    @Override
    public long submit(long sellerId, long listingId) {
        ListingDO listing = listingMapper.selectByIdForUpdate(listingId);
        requireOwner(listing, sellerId);
        if (listing.getStatus() != ListingStatus.DRAFT
                && listing.getStatus() != ListingStatus.CHANGES_REQUIRED) {
            throw new BusinessException(ResultCode.CONFLICT, "当前状态不能提交审核");
        }
        if (imageCodec.read(listing).isEmpty()) {
            // 图片是规则审核和 AI 风险判断的共同输入，没有图片不能进入审核队列。
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "至少需要一张商品图片");
        }
        UserDO seller = userMapper.selectById(sellerId);
        if (seller == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "卖家账号不存在");
        }
        boolean manualRequired = seller.getCompletedReviewCount() < 3;

        // 每次提审独立插入一条 listing_review 历史记录，保留历次 AI 证据与终审轨迹。
        long generation = listingReviewMapper.selectMaxGeneration(listingId) + 1;
        ListingReviewDO review = new ListingReviewDO();
        review.setListingId(listingId);
        review.setSellerId(sellerId);
        review.setGenerationNo(generation);
        review.setReviewStatus(ReviewStatus.PENDING_AI);
        review.setManualRequired(manualRequired);
        listingReviewMapper.insert(review);

        listing.setStatus(ListingStatus.PENDING_REVIEW);
        listing.setCurrentReviewId(review.getId());
        listing.setRejectionReason(null);
        listingMapper.updateById(listing);

        long aiTaskId = aiTaskService.createReviewTask(listingId, generation);
        // 商品主表、审核历史、AI 任务和 Outbox 同事务提交，确保 RabbitMQ 恢复后可可靠重投。
        outboxService.append("listing.review-requested", "listing", listingId,
                Map.of("listingId", listingId, "aiTaskId", aiTaskId,
                        "reviewGeneration", generation));
        return listingId;
    }

    @Transactional(readOnly = true)
    @Override
    public CursorPageVO<ListingVO> listVisible(String cursor, int requestedLimit) {
        int limit = Math.max(1, Math.min(requestedLimit, 50));
        List<ListingDO> rows = safeList(listingMapper.selectVisiblePage(parseCursor(cursor), limit + 1));
        return page(rows, limit);
    }

    @Transactional(readOnly = true)
    @Override
    public ListingVO getVisible(long listingId) {
        ListingDO listing = listingMapper.selectById(listingId);
        if (listing == null || !PUBLIC_STATUSES.contains(listing.getStatus())) {
            // 公开详情使用正白名单，新增内部状态默认不会暴露。
            throw new BusinessException(ResultCode.NOT_FOUND, "商品不存在");
        }
        UserDO seller = userMapper.selectById(listing.getSellerId());
        if (seller != null) {
            listing.setSellerDisplayName(seller.getDisplayName());
            listing.setSellerCreditScore(seller.getCreditScore());
        }
        return ListingVO.from(listing);
    }

    @Transactional(readOnly = true)
    @Override
    public ListingVO getForSeller(long sellerId, long listingId) {
        ListingDO listing = listingMapper.selectById(listingId);
        requireOwner(listing, sellerId);
        return ListingVO.from(listing);
    }

    @Transactional(readOnly = true)
    @Override
    public List<ListingVO> listMine(long sellerId) {
        return listingMapper.selectList(new LambdaQueryWrapper<ListingDO>()
                        .eq(ListingDO::getSellerId, sellerId)
                        .orderByDesc(ListingDO::getId)
                        .last("limit 20"))
                .stream().map(ListingVO::from).toList();
    }

    @Transactional(readOnly = true)
    @Override
    public CursorPageVO<ListingVO> pageMine(long sellerId, String cursor, String status, int limit) {
        return personalWorkspaceService.sellerListings(sellerId, cursor, status, limit);
    }

    private ListingDO buildDraft(long sellerId, CreateListingDTO request, BigDecimal startPrice,
                                 BigDecimal seckillPrice, BigDecimal shopPrice) {
        ListingDO listing = new ListingDO();
        listing.setSellerId(sellerId);
        listing.setTitle(request.title().trim());
        listing.setDescription(request.description().trim());
        listing.setCategoryCode(request.categoryCode().trim());
        listing.setConditionCode(request.conditionCode().trim());
        listing.setDefects(request.defects());
        listing.setStartPrice(startPrice);
        listing.setDurationHours(request.durationHours());
        listing.setScheduledStart(request.scheduledStart());
        listing.setAutoDowngrade(request.autoDowngrade());
        listing.setSeckillPrice(seckillPrice);
        listing.setShopPrice(shopPrice);
        listing.setChatEnabled(request.chatEnabled());
        // 新商品只能进入拍卖草稿，客户端不能绕过审核直接创建秒杀或商城渠道。
        listing.setStatus(ListingStatus.DRAFT);
        return listing;
    }

    private void requireEditable(ListingDO listing) {
        if (listing.getStatus() != ListingStatus.DRAFT
                && listing.getStatus() != ListingStatus.CHANGES_REQUIRED) {
            throw new BusinessException(ResultCode.CONFLICT, "当前状态不能修改图片");
        }
    }

    private void validateDowngrade(boolean enabled, BigDecimal startPrice,
                                   BigDecimal seckillPrice, BigDecimal shopPrice) {
        if (!enabled) {
            return;
        }
        // 自动降级必须一次授权完整价格链，避免流拍后系统猜测卖家底线。
        if (seckillPrice == null || shopPrice == null
                || shopPrice.signum() <= 0 || seckillPrice.signum() <= 0
                || shopPrice.compareTo(seckillPrice) > 0
                || seckillPrice.compareTo(startPrice) > 0) {
            throw new BusinessException(ResultCode.INVALID_ARGUMENT,
                    "自动降级价格必须满足 0 < 商城价 <= 秒杀价 <= 起拍价");
        }
    }

    private void validateScheduledStart(OffsetDateTime scheduledStart, OffsetDateTime now) {
        // 前端限制最早可选 30 分钟后，后端预留 1 分钟提交延迟容差（校验 >= now + 29 分钟）且不超过 7 天。
        if (scheduledStart == null
                || scheduledStart.isBefore(now.plusMinutes(29))
                || scheduledStart.isAfter(now.plusDays(7))) {
            throw new BusinessException(ResultCode.INVALID_ARGUMENT,
                    "计划开拍时间至少需晚于当前时间 30 分钟，且不超过 7 天");
        }
    }

    private void validateCodes(String categoryCode, String conditionCode) {
        if (!CATEGORY_CODES.contains(categoryCode.trim())) {
            throw new BusinessException(ResultCode.INVALID_ARGUMENT, "商品类目编码不受支持");
        }
        if (!CONDITION_CODES.contains(conditionCode.trim())) {
            throw new BusinessException(ResultCode.INVALID_ARGUMENT, "商品成色编码不受支持");
        }
    }

    private BigDecimal parseMoney(String value) {
        try {
            return new BigDecimal(value).setScale(2, RoundingMode.UNNECESSARY);
        } catch (NumberFormatException | ArithmeticException exception) {
            throw new BusinessException(ResultCode.INVALID_ARGUMENT, "金额必须最多两位小数");
        }
    }

    private BigDecimal parseOptionalMoney(String value) {
        return value == null || value.isBlank() ? null : parseMoney(value);
    }

    private Long parseCursor(String cursor) {
        if (cursor == null || cursor.isBlank()) {
            return null;
        }
        try {
            return Long.parseLong(cursor);
        } catch (NumberFormatException exception) {
            throw new BusinessException(ResultCode.INVALID_ARGUMENT, "游标格式不合法");
        }
    }

    private CursorPageVO<ListingVO> page(List<ListingDO> rows, int limit) {
        boolean hasMore = rows.size() > limit;
        List<ListingDO> selected = hasMore ? rows.subList(0, limit) : rows;
        String next = hasMore ? selected.getLast().getId().toString() : null;
        return new CursorPageVO<>(selected.stream().map(ListingVO::from).toList(), next);
    }

    private List<ListingDO> safeList(List<ListingDO> rows) {
        return rows == null ? List.of() : rows;
    }

    private void requireOwner(ListingDO listing, long sellerId) {
        if (listing == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "商品不存在");
        }
        if (!listing.getSellerId().equals(sellerId)) {
            throw new BusinessException(ResultCode.FORBIDDEN, "无权操作该商品");
        }
    }
}
