import { request } from '@/utils/request'
import service from '@/utils/request'

export const listReports = () => request({ url: '/c/reports' })
export const getReport = (id) => request({ url: `/c/reports/${id}` })

/**
 * 报告下载地址。
 * 后端返回的是【体检机构出具、管理端上传的 PDF 原件】,不是系统拼出来的文本。
 * 注意:这个地址不能直接 window.open —— 浏览器不会带 Authorization 头,
 *   会被后端判成未登录;真正下载请用下面的 downloadReport()。
 */
export const downloadUrl = (id) => `/api/c/reports/${id}/download`

/**
 * 下载报告 PDF:带 token 取二进制流,再由页面保存成文件。
 * responseType=blob 之后,后端若返回业务错误(JSON),
 * 拦截器拿到的是一个 application/json 的 Blob,交给 utils/download.js 还原提示。
 */
export const downloadReport = (id) =>
  service({ url: `/c/reports/${id}/download`, responseType: 'blob' })
