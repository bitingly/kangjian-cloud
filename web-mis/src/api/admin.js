import { request } from '@/utils/request'

/** 登录 */
export const login = (username, password) =>
  request({ url: '/admin/auth/login', method: 'POST', data: { username, password } })

/** 工作台 */
export const getDashboard = () => request({ url: '/admin/dashboard' })

/** 数据看板 */
export const getStatsOverview = () => request({ url: '/admin/stats/overview' })
export const getStatsDetail = () => request({ url: '/admin/stats/detail' })

/** 叫号 */
export const listQueue = () => request({ url: '/admin/queue' })
export const callQueue = (id) => request({ url: '/admin/queue/call', method: 'POST', data: { id } })
export const finishQueue = (id) => request({ url: '/admin/queue/finish', method: 'POST', data: { id } })

/** 体检录入 */
export const getExam = () => request({ url: '/admin/exam/current' })
export const saveExam = (data) => request({ url: '/admin/exam/current', method: 'PUT', data })

/** 签到核销 */
export const doCheckin = (checkinCode) =>
  request({ url: '/admin/checkin', method: 'POST', data: { checkinCode } })

/** 报告重试 */
export const retryReport = (id) =>
  request({ url: `/admin/report/${id}/retry`, method: 'POST' })
