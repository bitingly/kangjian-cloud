import { request } from '@/utils/request'

export const getProfile = () => request({ url: '/c/profile' })
export const updateProfile = (data) => request({ url: '/c/profile', method: 'PUT', data })

export const listFamily = () => request({ url: '/c/family' })
export const addFamily = (data) => request({ url: '/c/family', method: 'POST', data })
export const removeFamily = (id) => request({ url: `/c/family/${id}`, method: 'DELETE' })
