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

/** 可用优惠券 */
export const listCoupons = () => request({ url: '/c/coupons' })
