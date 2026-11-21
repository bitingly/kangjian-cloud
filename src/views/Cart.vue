<template>
  <div class="kj-container">
    <h1 class="kj-page-title">购物车</h1>
    <p class="kj-page-sub">勾选要购买的套餐,可调整数量</p>

    <div v-loading="cart.loading">
      <div v-if="cart.items.length" class="kj-card">
        <el-table :data="cart.items" size="large">
          <el-table-column width="56">
            <template #default="{ row }">
              <el-checkbox
                :model-value="row.selected"
                @change="(v) => cart.setSelected(row.id, v)"
              />
            </template>
          </el-table-column>
          <el-table-column label="套餐" min-width="260">
            <template #default="{ row }">
              <div class="cart-pkg">
                <span class="cart-cover">{{ row.cover }}</span>
                <span>{{ row.name }}</span>
              </div>
            </template>
          </el-table-column>
          <el-table-column label="单价" width="120">
            <template #default="{ row }">
              <span class="kj-price" style="font-size: 15px">¥{{ row.price }}</span>
            </template>
          </el-table-column>
          <el-table-column label="数量" width="150">
            <template #default="{ row }">
              <el-input-number
                :model-value="row.quantity"
                :min="1"
                :max="10"
                size="small"
                @change="(v) => cart.setQuantity(row.id, v)"
              />
            </template>
          </el-table-column>
          <el-table-column label="小计" width="120">
            <template #default="{ row }">
              <span class="kj-price" style="font-size: 15px">¥{{ row.price * row.quantity }}</span>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="90">
            <template #default="{ row }">
              <el-button text type="danger" size="small" @click="onRemove(row)">删除</el-button>
            </template>
          </el-table-column>
        </el-table>

        <div class="cart-foot">
          <div class="kj-muted">
            已选 <b style="color: var(--el-color-primary)">{{ cart.selectedCount }}</b> 件
          </div>
          <div class="cart-total">
            合计:<span class="kj-price" style="font-size: 22px">¥{{ cart.selectedAmount }}</span>
          </div>
          <el-button
            type="primary"
            size="large"
            :disabled="cart.selectedCount === 0"
            @click="onCheckout"
          >
            去结算
          </el-button>
        </div>
      </div>

      <el-empty v-else description="购物车还是空的" class="kj-empty">
        <el-button type="primary" @click="$router.push('/packages')">去看看套餐</el-button>
      </el-empty>
    </div>
  </div>
</template>

<script setup>
import { onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useCartStore } from '@/store/cart'

const cart = useCartStore()
const router = useRouter()

async function onRemove(row) {
  try {
    await ElMessageBox.confirm(`确定删除「${row.name}」?`, '提示', { type: 'warning' })
  } catch {
    return // 用户点了取消
  }
  const ok = await cart.remove(row.id)
  if (ok) ElMessage.success('已删除')
}

function onCheckout() {
  if (cart.selectedCount === 0) return ElMessage.warning('请先勾选要结算的套餐')
  router.push('/checkout')
}

onMounted(() => cart.load())
</script>

<style scoped>
.cart-pkg { display: flex; align-items: center; gap: 10px; }
.cart-cover {
  width: 44px; height: 44px; border-radius: 8px; flex: 0 0 auto;
  background: #ecf8f3; display: flex; align-items: center; justify-content: center; font-size: 22px;
}
.cart-foot {
  display: flex; align-items: center; justify-content: flex-end; gap: 20px;
  padding: 16px 18px; border-top: 1px solid var(--kj-line);
}
.cart-total { font-size: 14px; }
</style>
