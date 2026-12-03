/** 格式化工具 */

export function money(n) {
  if (n === null || n === undefined) return '—'
  return '¥' + Number(n).toFixed(2).replace(/\.00$/, '')
}

export function dateTime(str) {
  if (!str) return '—'
  return String(str).replace('T', ' ')
}

/** 订单/预约状态色 */
export function statusType(status) {
  // 预约状态
  if (status === '待体检') return 'warning'
  if (status === '已改约') return 'primary'
  if (status === '已完成') return 'success'
  const map = {
    待支付: 'warning',
    已支付: 'success',
    已预约: 'primary',
    已完成: 'info',
    已取消: 'danger',
    已退款: 'danger',
    待审核: 'warning',
    已通过: 'success',
    已驳回: 'danger',
    待录入: 'warning',
    已录入: 'success',
    生成中: 'warning',
    已生成: 'success',
    生成失败: 'danger',
    待上传: 'warning',
    已上传: 'success',
    上传失败: 'danger',
  }
  return map[status] || 'info'
}

/** 手机号脱敏:13812345678 -> 138****5678 */
export function maskPhone(phone) {
  if (!phone) return '—'
  return String(phone).replace(/(\d{3})\d{4}(\d{4})/, '$1****$2')
}
