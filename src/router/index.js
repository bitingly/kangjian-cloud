import { createRouter, createWebHistory } from 'vue-router'
import { getToken } from '@/utils/auth'

/**
 * MIS 端路由(对应设计文档 2.5 页面清单,共 25 个页面)
 * meta.menu = { group, title, icon } 供侧边栏渲染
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
    component: () => import('@/layout/MisLayout.vue'),
    redirect: '/dashboard',
    children: [
      { path: 'dashboard', name: 'dashboard', component: () => import('@/views/Dashboard.vue'),
        meta: { title: '工作台', menu: { group: '工作台' } } },

      { path: 'appointment/list', name: 'appointment-list', component: () => import('@/views/AppointmentList.vue'),
        meta: { title: '预约管理', menu: { group: '体检业务' } } },
      { path: 'checkin', name: 'checkin', component: () => import('@/views/Checkin.vue'),
        meta: { title: '签到接待', menu: { group: '体检业务' } } },
      { path: 'queue/screen', name: 'queue-screen', component: () => import('@/views/QueueScreen.vue'),
        meta: { title: '叫号大屏', menu: { group: '体检业务' } } },
      { path: 'doctor/workbench', name: 'doctor-workbench', component: () => import('@/views/DoctorWorkbench.vue'),
        meta: { title: '医生工作站', menu: { group: '体检业务' } } },
      { path: 'report/list', name: 'report-list', component: () => import('@/views/ReportList.vue'),
        meta: { title: '报告中心', menu: { group: '体检业务' } } },

      { path: 'package/list', name: 'package-list', component: () => import('@/views/PackageList.vue'),
        meta: { title: '套餐管理', menu: { group: '商品中心' } } },
      { path: 'package/edit/:id', name: 'package-edit', component: () => import('@/views/PackageEdit.vue'),
        meta: { title: '套餐编辑' } },
      { path: 'category', name: 'category', component: () => import('@/views/Category.vue'),
        meta: { title: '分类管理', menu: { group: '商品中心' } } },
      { path: 'store', name: 'store', component: () => import('@/views/Store.vue'),
        meta: { title: '门店管理', menu: { group: '商品中心' } } },
      { path: 'schedule', name: 'schedule', component: () => import('@/views/Schedule.vue'),
        meta: { title: '排期管理', menu: { group: '商品中心' } } },

      { path: 'customer/list', name: 'customer-list', component: () => import('@/views/CustomerList.vue'),
        meta: { title: '客户档案', menu: { group: '客户中心' } } },
      { path: 'customer/:id', name: 'customer-detail', component: () => import('@/views/CustomerDetail.vue'),
        meta: { title: '客户详情' } },

      { path: 'coupon', name: 'coupon', component: () => import('@/views/Coupon.vue'),
        meta: { title: '优惠券', menu: { group: '营销中心' } } },
      { path: 'activity', name: 'activity', component: () => import('@/views/Activity.vue'),
        meta: { title: '活动管理', menu: { group: '营销中心' } } },
      { path: 'rule', name: 'rule', component: () => import('@/views/Rule.vue'),
        meta: { title: '定价规则', menu: { group: '营销中心' } } },

      { path: 'stats', name: 'stats', component: () => import('@/views/Stats.vue'),
        meta: { title: '数据看板', menu: { group: '数据中心' } } },

      { path: 'system/user', name: 'system-user', component: () => import('@/views/SystemUser.vue'),
        meta: { title: '员工管理', menu: { group: '系统管理' } } },
      { path: 'system/role', name: 'system-role', component: () => import('@/views/SystemRole.vue'),
        meta: { title: '角色管理', menu: { group: '系统管理' } } },
      { path: 'system/menu', name: 'system-menu', component: () => import('@/views/SystemMenu.vue'),
        meta: { title: '菜单管理', menu: { group: '系统管理' } } },
      { path: 'system/dict', name: 'system-dict', component: () => import('@/views/SystemDict.vue'),
        meta: { title: '字典管理', menu: { group: '系统管理' } } },
      { path: 'system/dept', name: 'system-dept', component: () => import('@/views/SystemDept.vue'),
        meta: { title: '部门管理', menu: { group: '系统管理' } } },
      { path: 'system/log', name: 'system-log', component: () => import('@/views/SystemLog.vue'),
        meta: { title: '操作日志', menu: { group: '系统管理' } } },
      { path: 'system/audit', name: 'system-audit', component: () => import('@/views/SystemAudit.vue'),
        meta: { title: '审计日志', menu: { group: '系统管理' } } },
    ],
  },
  { path: '/:pathMatch(.*)*', redirect: '/dashboard' },
]

const router = createRouter({
  history: createWebHistory(),
  routes,
  scrollBehavior: () => ({ top: 0 }),
})

router.beforeEach((to) => {
  document.title = (to.meta.title ? to.meta.title + ' · ' : '') + '康检云管理端'
  if (!to.meta.public && !getToken()) {
    return { path: '/login', query: { redirect: to.fullPath } }
  }
  return true
})

export default router
