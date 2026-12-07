/**
 * MIS「操作日志」页接口。
 *
 * 单开一个只读接口,不走通用 CRUD:日志是流水,没有增删改,
 * 塞进 /api/admin/{domain} 会让 ?domain=oper-log 出现在业务域下拉里。
 */
import service from '@/utils/request'

/** 列表:GET /api/admin/oper-log?page&size&keyword&status → { total, list } */
export const listOperLogs = (params) =>
  service({ url: '/admin/oper-log', params })
