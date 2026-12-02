import { request } from '@/utils/request'

/** 套餐列表(支持 category / keyword / sortBy / page / size) */
export const listPackages = (params) => request({ url: '/c/packages', params })

/** 套餐详情(含检查组、检查项三层结构) */
export const getPackage = (id) => request({ url: `/c/packages/${id}` })

/** 分类列表 */
export const listCategories = () => request({ url: '/c/categories' })

/** 门店列表 */
export const listStores = () => request({ url: '/c/stores' })

/** 号源(日期 × 时段 × 容量) */
export const listSchedules = (params) => request({ url: '/c/schedules', params })

/**
 * 日期范围号源摘要(每天是否有号 / 剩余号数)
 * ★ silent: 这是"增强信息",后端没实现或出错时只是少一个号源条,
 *   不该弹红字打扰用户 → 静默失败,页面自动降级
 */
export const listScheduleDates = (params) =>
  request({ url: '/c/schedules/dates', params, silent: true })

/**
 * 可用优惠券
 * ★ silent: 加载失败时页面只是没有可选券(仍能正常下单),不该弹错误
 */
export const listCoupons = () => request({ url: '/c/coupons', silent: true })