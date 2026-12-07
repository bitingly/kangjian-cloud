/**
 * MIS「报告管理 / 报告录入」页用到的接口。
 *
 * 列表 / 详情走通用 CRUD(后端 domain = report),其余是专用接口:
 *   GET  /api/admin/report/{id}/fill     录入清单(套餐该查的项 + 已填结果)
 *   PUT  /api/admin/report/{id}/fill     保存录入(全量覆盖)
 *   POST /api/admin/report/{id}/audit    审核出报告(审核后锁定)
 *   GET  /api/admin/report/{id}/export   导出结构化 xlsx
 *
 * 报告的推进状态看体检记录:0 未开始 / 1 录入中 / 2 待审核 / 3 已审核。
 * PDF 原件的上传 / 下载已下线,不再有上传接口。
 */
import service from '@/utils/request'
import * as crud from './crud'

/** 列表:GET /api/admin/report?page&size&keyword&status → { total, list } */
export const listReports = (params) => crud.list('report', params)

/** 详情:GET /api/admin/report/{id} */
export const getReport = (id) => crud.getOne('report', id)

/* ==================== 结构化录入 ==================== */

/** 录入清单:套餐该查的每一项 + 已填结果(没填的 resultValue 为 null) */
export const getFill = (id) => service({ url: `/admin/report/${id}/fill` })

/**
 * 保存录入。body 只有 { items: [{ itemId, resultValue, doctorAdvice }] } ——
 * 异常标记由后端按参考范围算,前端传了也不认。
 */
export const saveFill = (id, data) =>
  service({ url: `/admin/report/${id}/fill`, method: 'PUT', data })

/** 审核出报告:审核后录入内容锁定 */
export const auditReport = (id, data) =>
  service({ url: `/admin/report/${id}/audit`, method: 'POST', data })

/**
 * 导出结构化报告(xlsx) → 二进制流。
 * 和其它下载一样:不能 window.open(/api/admin/** 要 Authorization 头)。
 */
export const exportReport = (id) =>
  service({ url: `/admin/report/${id}/export`, responseType: 'blob' })
