/**
 * MIS「报告上传」页用到的接口。
 *
 * 列表 / 详情仍然走通用 CRUD(后端 domain = report),只有「上传 PDF」是专用接口:
 *   POST /api/admin/report/{id}/file   multipart/form-data,参数名固定为 file
 */
import service from '@/utils/request'
import * as crud from './crud'

/** 列表:GET /api/admin/report?page&size&keyword&status → { total, list } */
export const listReports = (params) => crud.list('report', params)

/** 详情:GET /api/admin/report/{id} */
export const getReport = (id) => crud.getOne('report', id)

/**
 * 上传 / 重新上传报告 PDF(重复上传会覆盖旧文件)。
 * 后端校验:扩展名 .pdf + content-type application/pdf + 文件头 %PDF-,大小 ≤ 20MB。
 */
export function uploadReportFile(id, file) {
  const form = new FormData()
  form.append('file', file)
  return service({
    url: `/admin/report/${id}/file`,
    method: 'POST',
    data: form,
    // 20MB 的 PDF 在慢网络下会超过默认的 15s,这里单独放宽
    timeout: 120000,
  })
}
