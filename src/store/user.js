import { defineStore } from 'pinia'
import { ref, computed } from 'vue'
import { getToken, setToken as saveToken, getUser, setUser, clearToken } from '@/utils/auth'
import { login as loginApi, register as registerApi } from '@/api/auth'

export const useUserStore = defineStore('user', () => {
  const token = ref(getToken())
  const user = ref(getUser())

  const isLogin = computed(() => !!token.value)
  const userName = computed(() => user.value?.name || user.value?.nickname || '未登录')

  /** 登录:account 是邮箱或用户名 */
  async function login(account, password) {
    const data = await loginApi(account, password)
    if (!data || !data.token) {
      throw new Error('登录失败:后端返回数据为空')
    }
    applyLogin(data)
    return data.user
  }

  /** 注册成功后直接登录 */
  async function register(payload) {
    const data = await registerApi(payload)
    if (!data || !data.token) {
      throw new Error('注册失败:后端返回数据为空')
    }
    applyLogin(data)
    return data.user
  }

  function applyLogin(data) {
    token.value = data.token
    user.value = data.user
    saveToken(data.token)
    setUser(data.user)
  }

  function logout() {
    token.value = ''
    user.value = null
    clearToken()
  }

  return { token, user, isLogin, userName, login, register, logout }
})