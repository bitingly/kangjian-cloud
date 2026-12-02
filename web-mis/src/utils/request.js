/**
 * MIS 端 Axios 封装(实战项目:全部请求走后端,不使用 mock)
 */
import axios from 'axios'
import { ElMessage } from 'element-plus'
import { getToken, clearToken } from './auth'

const service = axios.create({ baseURL: '/api', timeout: 15000 })

service.interceptors.request.use((config) => {
  const token = getToken()
  if (token) config.headers.Authorization = 'Bearer ' + token
  return config
})

service.interceptors.response.use(
  (res) => {
    const body = res.data
    if (body && typeof body === 'object' && 'code' in body) {
      if (body.code === 200) return body.data
      if (body.code === 401) {
        clearToken()
        ElMessage.error('登录已过期')
        setTimeout(() => (location.href = '/login'), 800)
        return Promise.reject(new Error(body.msg))
      }
      ElMessage.error(body.msg || '请求失败')
      return Promise.reject(new Error(body.msg))
    }
    return body
  },
  (err) => {
    const status = err?.response?.status
    if (status === 401) {
      clearToken()
      ElMessage.error('登录已过期')
      setTimeout(() => (location.href = '/login'), 800)
    } else {
      ElMessage.error(status ? `请求失败(HTTP ${status})` : '网络异常,请检查后端是否启动')
    }
    return Promise.reject(err)
  }
)

export function request({ url, method = 'GET', params, data }) {
  return service({ url, method, params, data })
}

export default service
