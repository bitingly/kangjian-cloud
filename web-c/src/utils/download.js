/**
 * 文件下载小工具(报告 xlsx 导出用)。
 *
 * 为什么不直接用 window.open / <a href>:
 *   /api/c/** 需要 Authorization 头,浏览器直接跳转不会带,后端会返回 401。
 *   所以用 axios(responseType=blob)取回二进制,再用 Blob + <a download> 存盘。
 */

/**
 * 把响应体保存成文件。
 *
 * @param {Blob} blob  axios 响应体(responseType=blob)
 * @param {string} filename 保存时的文件名(后端也给 Content-Disposition,这里用前端已知的名字)
 * @returns {Promise<{ok: boolean, msg?: string}>} 后端业务错误时 ok=false,msg 是人话
 */
export async function saveResponseAsFile(blob, filename) {
  if (!blob || typeof blob.text !== 'function') {
    return { ok: false, msg: '下载失败,请稍后重试' }
  }
  // 业务失败(未审核 / 无结果)后端返回的是 JSON,但 responseType=blob 会把它包成 Blob
  if (blob.type && blob.type.includes('json')) {
    const text = await blob.text().catch(() => '')
    try {
      return { ok: false, msg: JSON.parse(text).msg || '下载失败' }
    } catch (e) {
      return { ok: false, msg: '下载失败,请稍后重试' }
    }
  }

  const url = URL.createObjectURL(blob)
  const a = document.createElement('a')
  a.href = url
  a.download = filename || 'report.xlsx'
  a.style.display = 'none'
  document.body.appendChild(a)
  a.click()
  a.remove()
  // 立刻 revoke 在部分浏览器会打断下载,放到下一轮事件循环
  setTimeout(() => URL.revokeObjectURL(url), 0)
  return { ok: true }
}
