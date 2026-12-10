package com.lotflow.vo;

import com.lotflow.entity.ListingDO;
import com.lotflow.entity.ListingImageDO;
import com.lotflow.entity.enums.DomainEnums.ListingStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/**
 * 商品公开视图，金额和主键 ID 统一以字符串形式输出避免前端精度丢失。
 *
 * @author LotFlow
 * @date 2026/12/09
 */
public record ListingVO(
        String id,
        String sellerId,
        String title,
        String description,
        String categoryCode,
        String conditionCode,
        String defects,
        String startPrice,
        String seckillPrice,
        String shopPrice,
        int durationHours,
        OffsetDateTime scheduledStart,
        boolean autoDowngrade,
        String status,
        String rejectionReason,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt,
        long version,
        String coverImageUrl,
        List<String> imageUrls,
        String sellerName,
        Integer sellerCreditScore
) {
    private static final Logger LOG = LoggerFactory.getLogger(ListingVO.class);
    private static final ObjectMapper IMAGE_MAPPER = new ObjectMapper();
    private static final TypeReference<List<ListingImageDO>> IMAGE_LIST_TYPE = new TypeReference<>() {
    };
    private static final Set<ListingStatus> PUBLIC_IMAGE_STATUSES = Set.of(
            ListingStatus.SCHEDULED,
            ListingStatus.AUCTION_LIVE,
            ListingStatus.SECKILL,
            ListingStatus.SHOP
    );

    public static ListingVO from(ListingDO listing) {
        List<String> urls = extractPublicImageUrls(listing);
        String cover = urls.isEmpty() ? null : urls.getFirst();
        return new ListingVO(listing.getId().toString(), listing.getSellerId().toString(),
                listing.getTitle(), listing.getDescription(), listing.getCategoryCode(),
                listing.getConditionCode(), listing.getDefects(), money(listing.getStartPrice()),
                money(listing.getSeckillPrice()), money(listing.getShopPrice()),
                listing.getDurationHours() == null ? 0 : listing.getDurationHours(),
                listing.getScheduledStart(),
                Boolean.TRUE.equals(listing.getAutoDowngrade()), listing.getStatus().name(),
                listing.getRejectionReason(), listing.getCreateTime(), listing.getUpdateTime(),
                listing.getVersion() == null ? 0L : listing.getVersion(),
                cover, urls,
                listing.getSellerDisplayName(), listing.getSellerCreditScore());
    }

    private static List<String> extractPublicImageUrls(ListingDO listing) {
        if (listing == null || listing.getId() == null
                || listing.getStatus() == null
                || !PUBLIC_IMAGE_STATUSES.contains(listing.getStatus())
                || listing.getImagesJson() == null
                || listing.getImagesJson().isBlank()) {
            return List.of();
        }
        try {
            List<ListingImageDO> images = IMAGE_MAPPER.readValue(listing.getImagesJson(), IMAGE_LIST_TYPE);
            if (images == null || images.isEmpty()) {
                return List.of();
            }
            return images.stream()
                    .filter(image -> image != null && image.getId() != null)
                    .sorted(Comparator.comparing(
                            image -> image.getSortOrder() == null ? Integer.MAX_VALUE : image.getSortOrder()))
                    .map(image -> "/api/v1/media/listings/" + listing.getId() + "/images/" + image.getId())
                    .toList();
        } catch (JacksonException exception) {
            LOG.warn("failed to parse listing images_json, listingId={}", listing.getId(), exception);
            return List.of();
        }
    }

    private static String money(BigDecimal value) {
        return value == null ? null : value.toPlainString();
    }
}
