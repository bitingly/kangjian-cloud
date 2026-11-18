import { defineStore } from 'pinia'
import { ref, computed } from 'vue'
import { getCart, addToCart, updateCartItem, removeCartItem } from '@/api/cart'

export const useCartStore = defineStore('cart', () => {
  const items = ref([])
  const loading = ref(false)

  const selectedItems = computed(() => items.value.filter((i) => i.selected))
  const selectedCount = computed(() => selectedItems.value.reduce((s, i) => s + i.quantity, 0))
  const selectedAmount = computed(() => selectedItems.value.reduce((s, i) => s + i.price * i.quantity, 0))
  const totalCount = computed(() => items.value.reduce((s, i) => s + i.quantity, 0))

  async function load() {
    loading.value = true
    try {
      items.value = (await getCart()) || []
    } catch (e) {
      // 后端还没实现 /c/cart 时不要让整个页面报错
      console.warn('[cart] 购物车加载失败(后端可能还没实现 /c/cart):', e?.message || e)
      items.value = []
    } finally {
      loading.value = false
    }
  }

  async function add(packageId) {
    await addToCart(packageId)
    await load()
  }

  async function setQuantity(id, quantity) {
    await updateCartItem(id, { quantity })
    await load()
  }

  async function setSelected(id, selected) {
    await updateCartItem(id, { selected })
    await load()
  }

  async function remove(id) {
    await removeCartItem(id)
    await load()
  }

  return {
    items, loading,
    selectedItems, selectedCount, selectedAmount, totalCount,
    load, add, setQuantity, setSelected, remove,
  }
})
