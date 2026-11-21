import { request } from '@/utils/request'

/** 我的购物车(GET /c/cart,无参数,人从 token 取) */
export const getCart = () => request({ url: '/c/cart' })

/**
 * 加入购物车(POST /c/cart {packageId} 或 {packageId, quantity})
 * ★ quantity 不传时后端默认 1 —— 前端"加入购物车"只传 packageId 就够
 */
export const addToCart = (packageId, quantity) =>
  request({
    url: '/c/cart',
    method: 'POST',
    data: quantity && quantity > 1 ? { packageId, quantity } : { packageId },
  })

/** 修改购物车项(PUT /c/cart/{id},{quantity} 或 {selected}) */
export const updateCartItem = (id, data) => request({ url: `/c/cart/${id}`, method: 'PUT', data })

/** 删除购物车项(DELETE /c/cart/{id}) */
export const removeCartItem = (id) => request({ url: `/c/cart/${id}`, method: 'DELETE' })