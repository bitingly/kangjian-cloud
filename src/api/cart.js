import { request } from '@/utils/request'

export const getCart = () => request({ url: '/c/cart' })
export const addToCart = (packageId) => request({ url: '/c/cart', method: 'POST', data: { packageId } })
export const updateCartItem = (id, data) => request({ url: `/c/cart/${id}`, method: 'PUT', data })
export const removeCartItem = (id) => request({ url: `/c/cart/${id}`, method: 'DELETE' })
