import type { AuctionVO, ListingVO } from '@/types/api'
import type { ArtworkKind, ChannelType, MarketLot } from '@/types/catalog'
import { assetClass, categoryText, conditionText } from '@/utils/format'

export const channelLabels: Record<ChannelType, string> = {
  auction: '拍卖',
  seckill: '秒杀',
  shop: '商城',
}

function artworkFor(categoryCode: string, index: number): ArtworkKind {
  switch (categoryCode) {
    case 'PHONE_PC':
      return 'console'
    case 'DIGITAL_AUDIO':
      return index % 2 === 0 ? 'camera' : 'speaker'
    case 'TOYS_CARDS':
      return index % 2 === 0 ? 'figurine' : 'cards'
    case 'FASHION_BAG':
      return 'watch'
    case 'WATCH_JEWELRY':
      return 'watch'
    case 'HOME_APPLIANCE':
      return 'mug'
    case 'SPORTS_MUSIC':
      return 'guitar'
    case 'ART_COLLECTIBLE':
      return 'vase'
    default:
      return (['camera', 'console', 'mug', 'guitar'] as const)[index % 4] || 'camera'
  }
}

export function channelForStatus(status: string, fallback: ChannelType = 'auction'): ChannelType {
  if (status === 'SECKILL') return 'seckill'
  if (status === 'SHOP') return 'shop'
  if (status === 'AUCTION_LIVE' || status === 'SCHEDULED' || status === 'WAITING_SELLER_DECISION') {
    return 'auction'
  }
  return fallback
}

export function listingToMarketLot(
  listing: ListingVO,
  auction?: AuctionVO | null,
  index = 0,
  channel = channelForStatus(listing.status),
): MarketLot {
  const price = auction?.currentPrice
    || (channel === 'seckill' ? listing.seckillPrice : channel === 'shop' ? listing.shopPrice : null)
    || listing.startPrice

  return {
    id: listing.id,
    auctionId: auction?.id,
    lotNo: `#${listing.id}`,
    channel,
    title: listing.title,
    subtitle: listing.description || listing.defects || '',
    description: listing.description || '',
    price,
    startPrice: listing.startPrice,
    seckillPrice: listing.seckillPrice,
    shopPrice: listing.shopPrice,
    deposit: null,
    bidCount: auction ? auction.bidCount : null,
    endsAt: auction?.endTime || null,
    status: listing.status,
    artwork: artworkFor(listing.categoryCode, index),
    tone: assetClass(index),
    sellerName: listing.sellerName || null,
    sellerCreditScore: listing.sellerCreditScore ?? null,
    autoDowngrade: listing.autoDowngrade,
    categoryCode: listing.categoryCode,
    category: categoryText(listing.categoryCode),
    conditionCode: listing.conditionCode,
    condition: conditionText(listing.conditionCode),
    defects: listing.defects || '',
    coverImageUrl: listing.coverImageUrl || listing.imageUrls?.[0] || null,
    imageUrls: listing.imageUrls || [],
  }
}
