import { request } from '@/utils/request'

export const getProfile = () => request({ url: '/c/profile' })
export const updateProfile = (data) => request({ url: '/c/profile', method: 'PUT', data })
