/**
 * Axios 封装(实战项目:全部请求走后端,不使用 mock)
 * ------------------------------------------------------------
 * 后端统一返回 { code, msg, data },这里把外壳拆掉,业务代码直接拿 data
 * ------------------------------------------------------------
 * ★ silent: true 表示"失败也不弹 toast"
 *   用于【非关键数据】:号源摘要、优惠券等 —— 后端还没实现/出错时,
 *   页面只是少一块内容,不应该用红字打扰用户。
 *   401(登录过期)永远会提示,不受 silent 影响。
 */
import axios from 'axios'
import { ElMessage } from 'element-plus'
import { getToken, clearToken } from './auth'

const service = axios.create({
  baseURL: '/api',
  timeout: 15000,
})

// 请求拦截:带 token
service.interceptors.request.use((config) => {
  const token = getToken()
  if (token) config.headers.Authorization = 'Bearer ' + token
  return config
})

// 响应拦截:拆壳 + 统一报错
// ★ 设计原则:
//   1) 业务失败【不 reject】,避免 Uncaught (in promise) / Vue mounted hook 报错;
//   2) 失败时统一返回【空数组 []】:
//        res.list      → undefined  → 页面里 `res.list || []` 正常
//        res.total     → undefined  → 页面里 `res.total || 0` 正常
//        categories =  → []         → v-for 渲染空,不会把 {code,msg} 当分类渲染出来
//   3) 5xx 只进控制台(后端 bug / 接口没实现),4xx 才弹 toast(用户能理解的业务错误)。
//   4) 传了 silent: true 的请求,4xx/5xx 都只进控制台,不弹 toast。
service.interceptors.response.use(
  (res) => {
    const body = res.data
    const silent = res.config?.silent === true
    if (body && typeof body === 'object' && 'code' in body) {
      if (body.code === 200) return body.data
      if (body.code === 401) {
        clearToken()
        ElMessage.error('登录已过期,请重新登录')
        setTimeout(() => (location.href = '/login'), 800)
        return []
      }
      // ★ 5xx / 404 / silent 请求 → 只进控制台,不打扰用户
      if (body.code >= 500 || body.code === 404 || silent) {
        console.error('[API]', body.code, body.msg, res.config?.url)
      } else {
        // 4xx = 用户能理解的业务错误(参数错、没权限、数据不存在)→ 弹提示
        ElMessage.error(body.msg || '请求失败')
      }
      return []
    }
    return body
  },
  (err) => {
    const status = err?.response?.status
    const silent = err.config?.silent === true
    if (status === 401) {
      clearToken()
      ElMessage.error('登录已过期,请重新登录')
      setTimeout(() => (location.href = '/login'), 800)
      return []
    }
    if (silent) {
      console.error('[API] HTTP', status, err.config?.url)
      return []
    }
    ElMessage.error(status ? `请求失败(HTTP ${status})` : '网络异常,请检查后端是否启动')
    return []
  }
)

/** 统一的请求入口。silent: true 时失败不弹 toast(非关键数据用) */
export function request({ url, method = 'GET', params, data, silent = false }) {
  return service({ url, method, params, data, silent })
}

export default service