/**
 * 通用 CRUD API(对应后端 /api/admin/{domain})
 * 20 张业务表共用这一套,页面里只需要传 domain
 *   list('package', { page, size, keyword })  → { total, list }
 *   getOne('package', id)
 *   create('package', dto)
 *   update('package', id, dto)
 *   remove('package', id)
 */
import { request } from '@/utils/request'

export const list = (domain, params) => request({ url: `/admin/${domain}`, params })

export const getOne = (domain, id) => request({ url: `/admin/${domain}/${id}` })

export const create = (domain, data) =>
  request({ url: `/admin/${domain}`, method: 'POST', data })

export const update = (domain, id, data) =>
  request({ url: `/admin/${domain}/${id}`, method: 'PUT', data })

export const remove = (domain, id) =>
  request({ url: `/admin/${domain}/${id}`, method: 'DELETE' })
