<template>
  <div v-loading="loading" class="kj-container">
    <el-page-header content="订单详情" @back="$router.back()" style="margin-bottom: 18px" />

    <template v-if="order">
      <div class="kj-card kj-mb">
        <div class="kj-card-head">
          <span>订单信息</span>
          <el-tag :type="statusType(order.status)" effect="light">{{ order.status }}</el-tag>
        </div>
        <div class="kj-card-body">
          <el-descriptions :column="2" border>
            <el-descriptions-item label="订单号">
              <span class="kj-mono">{{ order.orderNo }}</span>
            </el-descriptions-item>
            <el-descriptions-item label="下单时间">{{ order.createTime }}</el-descriptions-item>
            <el-descriptions-item label="下单人">{{ order.customerName }}</el-descriptions-item>
            <el-descriptions-item label="门店">{{ order.storeName }}</el-descriptions-item>
            <el-descriptions-item label="预约日期">{{ order.appointmentDate || '未预约' }}</el-descriptions-item>
            <el-descriptions-item label="预约时段">{{ order.appointmentSlot || '—' }}</el-descriptions-item>
          </el-descriptions>
        </div>
      </div>

      <!-- 订单快照:面试亮点,历史订单不受主数据变更影响 -->
      <div class="kj-card kj-mb">
        <div class="kj-card-head">
          <span>套餐明细(下单快照)</span>
          <el-tooltip content="下单瞬间把套餐 → 检查组 → 检查项 → 价格整包快照成 JSON,运营改价不影响历史订单">
            <el-tag size="small" type="success" effect="plain">快照</el-tag>
          </el-tooltip>
        </div>
        <el-table :data="order.packageList" size="small">
          <el-table-column prop="name" label="套餐" min-width="200" />
          <el-table-column prop="quantity" label="数量" width="80" />
          <el-table-column label="单价" width="120">
            <template #default="{ row }">¥{{ row.price }}</template>
          </el-table-column>
          <el-table-column label="小计" width="120">
            <template #default="{ row }">¥{{ row.price * row.quantity }}</template>
          </el-table-column>
        </el-table>
      </div>

      <div class="kj-card">
        <div class="kj-card-body amount-row">
          <div>
            <div class="kj-muted">商品合计 ¥{{ order.amount + (order.discount || 0) }}</div>
            <div class="kj-muted">优惠 -¥{{ order.discount || 0 }}</div>
            <div style="margin-top: 8px">
              应付:<span class="kj-price" style="font-size: 22px">¥{{ order.amount }}</span>
            </div>
          </div>
          <div class="amount-actions">
            <el-button v-if="order.status === '待支付'" type="primary" @click="$router.push(`/pay/${order.orderNo}`)">去支付</el-button>
            <el-button v-if="order.status === '已预约'" type="primary" @click="$router.push('/appointments')">查看预约</el-button>
            <el-button @click="$router.push('/orders')">返回列表</el-button>
          </div>
        </div>
      </div>
    </template>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { useRoute } from 'vue-router'
import { getOrder } from '@/api/order'
import { statusType } from '@/utils/format'

const route = useRoute()
const loading = ref(false)
const order = ref(null)

onMounted(async () => {
  loading.value = true
  try {
    order.value = await getOrder(route.params.no)
  } finally {
    loading.value = false
  }
})
</script>

<style scoped>
.amount-row { display: flex; justify-content: space-between; align-items: flex-end; flex-wrap: wrap; gap: 12px; }
.amount-actions { display: flex; gap: 10px; }
</style>
