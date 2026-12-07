import { defineStore } from 'pinia'
import { ref, computed } from 'vue'
import { getToken, setToken as saveToken, getUser, setUser, clearToken } from '@/utils/auth'
import { login as loginApi } from '@/api/admin'

export const useUserStore = defineStore('misUser', () => {
  const token = ref(getToken())
  const user = ref(getUser())

  const isLogin = computed(() => !!token.value)
  const realName = computed(() => user.value?.realName || '未登录')
  const roles = computed(() => user.value?.roles || [])
  const permissions = computed(() => user.value?.permissions || [])

  /** 是否有某个按钮权限(超级管理员 * 全放行) */
  function hasPerm(code) {
    if (!code) return true
    const perms = user.value?.permissions
    // 旧登录态(升级前签发的 token)里没有 permissions 字段:此时不隐藏按钮,
    // 把"能不能做"交给服务端 PermissionInterceptor 判 —— 前端隐藏只是体验,不是边界
    if (!Array.isArray(perms)) return true
    return perms.includes('*') || perms.includes(code)
  }

  async function login(username, password) {
    const data = await loginApi(username, password)
    token.value = data.token
    user.value = data.user
    saveToken(data.token)
    setUser(data.user)
    return data.user
  }

  function logout() {
    token.value = ''
    user.value = null
    clearToken()
  }

  return { token, user, isLogin, realName, roles, permissions, hasPerm, login, logout }
})
