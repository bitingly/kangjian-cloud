import { request } from '@/utils/request'

/** 我的订单(可按 status 过滤) */
export const listOrders = (params) => request({ url: '/c/orders', params })

/** 订单详情 */
export const getOrder = (orderNo) => request({ url: `/c/orders/${orderNo}` })

/** 创建订单(下单快照在后端生成) */
export const createOrder = (data) => request({ url: '/c/orders', method: 'POST', data })

/** 模拟支付 */
export const payOrder = (orderNo) => request({ url: `/c/pay/${orderNo}`, method: 'POST' })

/** 取消订单(已支付的会标已退款;已预约的会同步取消并还号) */
export const cancelOrder = (orderNo, reason) => request({ url: `/c/orders/${orderNo}/cancel`, method: 'POST', data: { reason } })
