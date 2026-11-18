import { createRouter, createWebHistory } from 'vue-router'
import { getToken } from '@/utils/auth'

/**
 * C 端路由(对应设计文档 2.5 页面清单)
 * 不需要登录也能浏览套餐;下单/订单/预约/报告需要登录
 */
const routes = [
  {
    path: '/login',
    name: 'login',
    component: () => import('@/views/Login.vue'),
    meta: { public: true, title: '登录' },
  },
  {
    path: '/',
    component: () => import('@/layout/CustomerLayout.vue'),
    children: [
      { path: '', name: 'home', component: () => import('@/views/Home.vue'), meta: { title: '首页' } },
      { path: 'packages', name: 'packages', component: () => import('@/views/PackageList.vue'), meta: { title: '套餐列表' } },
      { path: 'packages/:id', name: 'package-detail', component: () => import('@/views/PackageDetail.vue'), meta: { title: '套餐详情' } },
      { path: 'cart', name: 'cart', component: () => import('@/views/Cart.vue'), meta: { title: '购物车', auth: true } },
      { path: 'checkout', name: 'checkout', component: () => import('@/views/Checkout.vue'), meta: { title: '确认订单', auth: true } },
      { path: 'pay/:orderNo', name: 'pay', component: () => import('@/views/Pay.vue'), meta: { title: '模拟支付', auth: true } },
      { path: 'orders', name: 'orders', component: () => import('@/views/OrderList.vue'), meta: { title: '我的订单', auth: true } },
      { path: 'orders/:no', name: 'order-detail', component: () => import('@/views/OrderDetail.vue'), meta: { title: '订单详情', auth: true } },
      { path: 'appointments', name: 'appointments', component: () => import('@/views/AppointmentList.vue'), meta: { title: '我的预约', auth: true } },
      { path: 'appointments/:id', name: 'appointment-detail', component: () => import('@/views/AppointmentDetail.vue'), meta: { title: '预约详情', auth: true } },
      { path: 'reports', name: 'reports', component: () => import('@/views/ReportList.vue'), meta: { title: '我的报告', auth: true } },
      { path: 'reports/:id', name: 'report-detail', component: () => import('@/views/ReportDetail.vue'), meta: { title: '报告详情', auth: true } },
      { path: 'profile', name: 'profile', component: () => import('@/views/Profile.vue'), meta: { title: '个人中心', auth: true } },
      { path: 'profile/family', name: 'family', component: () => import('@/views/Family.vue'), meta: { title: '家庭成员', auth: true } },
    ],
  },
  { path: '/:pathMatch(.*)*', redirect: '/' },
]

const router = createRouter({
  history: createWebHistory(),
  routes,
  scrollBehavior: () => ({ top: 0 }),
})

router.beforeEach((to) => {
  document.title = (to.meta.title ? to.meta.title + ' · ' : '') + '康检云'
  if (to.meta.auth && !getToken()) {
    return { path: '/login', query: { redirect: to.fullPath } }
  }
  return true
})

export default router
