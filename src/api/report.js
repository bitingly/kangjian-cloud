import { request } from '@/utils/request'

export const listReports = () => request({ url: '/c/reports' })
export const getReport = (id) => request({ url: `/c/reports/${id}` })

/** 下载地址(后端生成 docx 后返回可下载 URL) */
export const downloadUrl = (id) => `/api/c/reports/${id}/download`
