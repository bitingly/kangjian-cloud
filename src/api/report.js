import { request } from '@/utils/request'

export const listReports = () => request({ url: '/c/reports' })
export const getReport = (id) => request({ url: `/c/reports/${id}` })

/** 下载地址(后端生成 UTF-8 纯文本 .txt 报告流;演示版导出,不是 PDF/docx) */
export const downloadUrl = (id) => `/api/c/reports/${id}/download`
