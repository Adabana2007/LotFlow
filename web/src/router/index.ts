import { createRouter, createWebHistory } from 'vue-router'
import { useAuthStore } from '@/stores/auth'

import PublicLayout from '@/layouts/PublicLayout.vue'
import UserLayout from '@/layouts/UserLayout.vue'
import AdminLayout from '@/layouts/AdminLayout.vue'

const router = createRouter({
  history: createWebHistory(import.meta.env.BASE_URL),
  routes: [
    {
      path: '/',
      component: PublicLayout,
      children: [
        { path: '', name: 'home', component: () => import('@/views/public/HomeView.vue'), meta: { title: '首页' } },
        { path: 'auctions', name: 'auctions', component: () => import('@/views/public/AuctionsView.vue'), meta: { title: '实时拍场' } },
        { path: 'seckill', name: 'seckill', component: () => import('@/views/public/MarketChannelView.vue'), props: { channel: 'seckill' }, meta: { title: '24h 限时秒杀' } },
        { path: 'shop', name: 'shop', component: () => import('@/views/public/MarketChannelView.vue'), props: { channel: 'shop' }, meta: { title: '精选一口价商城' } },
        { path: 'search', name: 'search', component: () => import('@/views/public/SearchView.vue'), meta: { title: '搜索物品' } },
        { path: 'listings/:id', name: 'listing-detail', component: () => import('@/views/public/ListingDetailView.vue'), meta: { title: '商品详情' } },
      ],
    },
    {
      path: '/',
      component: UserLayout,
      meta: { requiresUser: true },
      children: [
        { path: 'workspace', name: 'workspace', component: () => import('@/views/user/WorkspaceView.vue'), meta: { title: '我的主页' } },
        { path: 'workspace/listings', name: 'my-listings', component: () => import('@/views/user/MyListingsView.vue'), meta: { title: '我发布的' } },
        { path: 'workspace/listings/:id', name: 'listing-manage', component: () => import('@/views/user/ListingManageView.vue'), meta: { title: '物品管理' } },
        { path: 'workspace/listings/:id/unsold', name: 'unsold-decision', component: () => import('@/views/user/UnsoldDecisionView.vue'), meta: { title: '未拍出处理' } },
        { path: 'workspace/publish', name: 'publish', component: () => import('@/views/user/PublishView.vue'), meta: { title: '发布物品' } },
        { path: 'workspace/bids', name: 'my-bids', component: () => import('@/views/user/MyBidsView.vue'), meta: { title: '我的参拍' } },
        { path: 'orders', name: 'orders', component: () => import('@/views/user/OrdersView.vue'), meta: { title: '我的订单' } },
        { path: 'orders/:id', name: 'order-detail', component: () => import('@/views/user/OrderDetailView.vue'), meta: { title: '订单详情' } },
        { path: 'orders/:id/disputes/:disputeId', name: 'user-dispute-detail', component: () => import('@/views/user/DisputeDetailView.vue'), meta: { title: '售后详情' } },
        { path: 'wallet', name: 'wallet', component: () => import('@/views/user/WalletView.vue'), meta: { title: '我的余额' } },
        { path: 'messages', name: 'messages', component: () => import('@/views/user/MessagesView.vue'), meta: { title: '私信消息' } },
        { path: 'assistant', name: 'assistant', component: () => import('@/views/user/AssistantView.vue'), meta: { title: 'AI 顾问' } },
        { path: 'settings', name: 'settings', component: () => import('@/views/user/SettingsView.vue'), meta: { title: '账号设置' } },
      ],
    },
    { path: '/auth', name: 'auth', component: () => import('@/views/AuthView.vue'), meta: { title: '登录注册' } },
    {
      path: '/admin',
      component: AdminLayout,
      meta: { title: '运营后台', requiresAdmin: true },
      children: [
        { path: '', name: 'admin-overview', component: () => import('@/views/admin/AdminOverviewView.vue'), meta: { title: '运营总览' } },
        { path: 'reviews', name: 'admin-reviews', component: () => import('@/views/admin/AdminReviewsView.vue'), meta: { title: '商品审核' } },
        { path: 'reviews/:taskId', name: 'admin-review-detail', component: () => import('@/views/admin/AdminReviewDetailView.vue'), meta: { title: '审核详情' } },
        { path: 'risk', name: 'admin-risk', component: () => import('@/views/admin/AdminRiskView.vue'), meta: { title: '聊天风险' } },
        { path: 'disputes', name: 'admin-disputes', component: () => import('@/views/admin/AdminDisputesView.vue'), meta: { title: '交易争议' } },
        { path: 'disputes/:disputeId', name: 'admin-dispute-detail', component: () => import('@/views/admin/AdminDisputeDetailView.vue'), meta: { title: '争议裁决' } },
        { path: 'orders', name: 'admin-orders', component: () => import('@/views/admin/AdminOrdersView.vue'), meta: { title: '订单运营' } },
        { path: 'finance', name: 'admin-finance', component: () => import('@/views/admin/AdminFinanceView.vue'), meta: { title: '资金对账' } },
        { path: 'users', name: 'admin-users', component: () => import('@/views/admin/AdminUsersView.vue'), meta: { title: '用户信用' } },
        { path: 'inventory', name: 'admin-inventory', component: () => import('@/views/admin/AdminInventoryView.vue'), meta: { title: '库存诊断' } },
        { path: 'ai-logs', name: 'admin-ai-logs', component: () => import('@/views/admin/AdminAiLogsView.vue'), meta: { title: 'AI 审计与成本' } },
        { path: 'knowledge', name: 'admin-knowledge', component: () => import('@/views/admin/AdminKnowledgeView.vue'), meta: { title: '知识库与检索调试' } },
      ],
    },
    { path: '/:pathMatch(.*)*', name: 'not-found', component: () => import('@/views/NotFoundView.vue'), meta: { title: '页面不存在' } },
  ],
  scrollBehavior() {
    return { top: 0 }
  },
})

router.beforeEach(async (to) => {
  const auth = useAuthStore()
  await auth.restore()
  const requiresUser = to.matched.some((record) => record.meta.requiresUser)
  const requiresAdmin = to.matched.some((record) => record.meta.requiresAdmin)

  if ((requiresUser || requiresAdmin) && !auth.isAuthenticated) {
    return { name: 'auth', query: { redirect: to.fullPath } }
  }
  if (requiresAdmin && auth.isAuthenticated && !auth.isAdmin) return { name: 'home' }
  if (to.name === 'auth' && auth.isAuthenticated) return { name: 'workspace' }
  return true
})

export default router
