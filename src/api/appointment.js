import { request } from '@/utils/request'

export const listAppointments = (params) => request({ url: '/c/appointments', params })
export const getAppointment = (id) => request({ url: `/c/appointments/${id}` })

/** 约号(后端 Redis 预扣号源 + DB 乐观锁,防超售) */
export const createAppointment = (data) => request({ url: '/c/appointments', method: 'POST', data })
