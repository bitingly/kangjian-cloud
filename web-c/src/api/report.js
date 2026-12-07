import { request } from '@/utils/request'
import service from '@/utils/request'

export const listReports = () => request({ url: '/c/reports' })
export const getReport = (id) => request({ url: `/c/reports/${id}` })

/**
 * 下载结构化报告(xlsx)。
 *
 * 报告只有一种形态:医生逐项录入、审核后生成的结构化结果。
 * 只有审核出报告之后才能导出,未审核时后端返回业务错误(被包成 JSON Blob)。
 * PDF 原件下载已下线 —— 页面直接展示明细,需要留档就导 Excel。
 */
export const exportReportExcel = (id) =>
  service({ url: `/c/reports/${id}/export`, responseType: 'blob' })
