/** 格式化工具(管理端) */

export function money(n) {
  if (n === null || n === undefined) return '—'
  return '¥' + Number(n).toFixed(2).replace(/\.00$/, '')
}

export function dateTime(str) {
  if (!str) return '—'
  return String(str).replace('T', ' ')
}

/** 状态色(订单 / 预约 / 报告 / 审核共用) */
export function statusType(status) {
  const map = {
    待支付: 'warning',
    已支付: 'success',
    已预约: 'primary',
    已完成: 'info',
    已取消: 'danger',
    已退款: 'danger',
    已签到: 'success',
    待审核: 'warning',
    已审核: 'success',
    已驳回: 'danger',
    待录入: 'warning',
    录入中: 'primary',
    生成中: 'warning',
    已生成: 'success',
    生成失败: 'danger',
    待上传: 'warning',
    已上传: 'success',
    上传失败: 'danger',
    启用: 'success',
    停用: 'info',
    上线: 'success',
    下线: 'info',
  }
  return map[status] || 'info'
}

/** 手机号脱敏 */
export function maskPhone(phone) {
  if (!phone) return '—'
  return String(phone).replace(/(\d{3})\d{4}(\d{4})/, '$1****$2')
}

/** 身份证脱敏 */
export function maskIdCard(id) {
  if (!id) return '—'
  return String(id).replace(/^(\w{6})\w*(\w{4})$/, '$1**********$2')
}

/**
 * 性别显示(后端已统一为 0未知 / 1男 / 2女)。
 * 兼容老数据与缺字段:null / undefined / 空串 / 其它值一律显示"未知",
 *   不要再写 `gender === 1 ? '男' : '女'` —— 那样 0 和 null 都会被显示成"女"。
 */
export function genderText(gender) {
  const g = Number(gender)
  if (g === 1) return '男'
  if (g === 2) return '女'
  return '未知'
}
