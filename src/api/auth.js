import { request } from '@/utils/request'

/** 发送邮箱验证码 */
export const sendCode = (email) => request({ url: '/c/auth/sms', method: 'POST', data: { email } })

/** 注册:邮箱 + 验证码 + 密码 + 用户名 */
export const register = (data) => request({ url: '/c/auth/register', method: 'POST', data })

/** 登录:account 可以是邮箱或用户名 */
export const login = (account, password) =>
  request({ url: '/c/auth/login', method: 'POST', data: { account, password } })