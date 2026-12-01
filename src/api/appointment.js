import { request } from '@/utils/request'

export const listAppointments = (params) => request({ url: '/c/appointments', params })
export const getAppointment = (id) => request({ url: `/c/appointments/${id}` })

/** 约号(后端 Redis 预扣号源 + DB 乐观锁,防超售) */
export const createAppointment = (data) => request({ url: '/c/appointments', method: 'POST', data })

/** 改约(换日期时段) */
export const rescheduleAppointment = (id, data) => request({ url: `/c/appointments/${id}/reschedule`, method: 'POST', data })

/** 到店签到(返回排队号) */
export const checkinAppointment = (id) => request({ url: `/c/appointments/${id}/checkin`, method: 'POST' })
