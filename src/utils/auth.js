/** 本地存取 token / 用户信息 */
const TOKEN_KEY = 'kj_c_token'
const USER_KEY = 'kj_c_user'

export function getToken() {
  const token = localStorage.getItem(TOKEN_KEY) || ''
  // ★ 历史遗留:mock 阶段的假 token(mock-token-xxx),真实后端不认,直接清掉
  if (token.startsWith('mock-token')) {
    localStorage.removeItem(TOKEN_KEY)
    localStorage.removeItem(USER_KEY)
    return ''
  }
  return token
}

export function setToken(token) {
  if (!token) {
    localStorage.removeItem(TOKEN_KEY)
    return
  }
  localStorage.setItem(TOKEN_KEY, token)
}

/**
 * 读取本地用户信息。
 * ★ 防御:localStorage 里可能是脏数据(比如字符串 "undefined" / "null"),
 *   直接 JSON.parse 会抛 SyntaxError,导致整个 pinia store 崩溃、页面白屏。
 */
export function getUser() {
  const raw = localStorage.getItem(USER_KEY)
  // 空值或历史上写坏的字符串,直接当"没登录",并顺手清掉
  if (!raw || raw === 'undefined' || raw === 'null' || raw.trim() === '') {
    localStorage.removeItem(USER_KEY)
    return null
  }
  try {
    return JSON.parse(raw)
  } catch (e) {
    console.warn('[auth] 本地用户信息损坏,已清理:', raw)
    localStorage.removeItem(USER_KEY)
    return null
  }
}

export function setUser(user) {
  // ★ 防御:不要把 undefined/null 写成本地字符串 "undefined"
  if (user === undefined || user === null) {
    localStorage.removeItem(USER_KEY)
    return
  }
  localStorage.setItem(USER_KEY, JSON.stringify(user))
}

export function clearToken() {
  localStorage.removeItem(TOKEN_KEY)
  localStorage.removeItem(USER_KEY)
}