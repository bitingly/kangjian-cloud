import { defineStore } from 'pinia'
import { ref, computed } from 'vue'
import { ElMessage } from 'element-plus'
import { getCart, addToCart, updateCartItem, removeCartItem } from '@/api/cart'

/** ★ 与后端 CartAddDTO / CartUpdateDTO 的 @Max(10) 保持一致 */
export const MAX_QUANTITY = 10

/**
 * 购物车 store。
 * ★ 所有写操作返回 boolean:调用方(组件)据此决定要不要弹"成功"。
 *   request.js 在业务失败时【不抛错】而是返回 [],所以不能靠 try/catch 判断 ✗
 *   -> 统一用"操作前后状态是否变化"来判断成功 ✓
 */
export const useCartStore = defineStore('cart', () => {
  const items = ref([])
  const loading = ref(false)

  const selectedItems = computed(() => items.value.filter((i) => i.selected))
  const selectedCount = computed(() => selectedItems.value.reduce((s, i) => s + i.quantity, 0))
  const selectedAmount = computed(() => selectedItems.value.reduce((s, i) => s + i.price * i.quantity, 0))
  const totalCount = computed(() => items.value.reduce((s, i) => s + i.quantity, 0))

  const findItem = (id) => items.value.find((i) => i.id === id)

  async function load() {
    loading.value = true
    try {
      items.value = (await getCart()) || []
    } catch (e) {
      console.warn('[cart] 购物车加载失败:', e?.message || e)
      items.value = []
    } finally {
      loading.value = false
    }
  }

  /** 加入购物车。成功(数量真的增加了)返回 true */
  async function add(packageId, quantity = 1) {
    const exist = items.value.find((i) => i.packageId === packageId)
    if (exist && exist.quantity >= MAX_QUANTITY) {
      ElMessage.warning(`同一套餐最多购买 ${MAX_QUANTITY} 份,购物车已有 ${exist.quantity} 份`)
      return false
    }
    const before = totalCount.value
    await addToCart(packageId, quantity)
    await load()
    return totalCount.value > before
  }

  /** 改数量。成功返回 true(数量没变化时也视为成功) */
  async function setQuantity(id, quantity) {
    const q = Math.min(Math.max(Number(quantity) || 1, 1), MAX_QUANTITY)
    const cur = findItem(id)
    if (!cur) return false
    if (cur.quantity === q) return true
    await updateCartItem(id, { quantity: q })
    await load()
    return findItem(id)?.quantity === q
  }

  /** 勾选/取消勾选。成功返回 true */
  async function setSelected(id, selected) {
    const val = !!selected
    const cur = findItem(id)
    if (!cur) return false
    if (!!cur.selected === val) return true
    await updateCartItem(id, { selected: val })
    await load()
    return !!findItem(id)?.selected === val
  }

  /** 删除。成功返回 true */
  async function remove(id) {
    const before = items.value.length
    await removeCartItem(id)
    await load()
    return items.value.length < before
  }

  return {
    items, loading,
    selectedItems, selectedCount, selectedAmount, totalCount,
    load, add, setQuantity, setSelected, remove,
  }
})