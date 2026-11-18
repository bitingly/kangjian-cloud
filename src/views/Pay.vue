<template>
  <div class="kj-container">
    <div v-loading="loading" class="pay-wrap">
      <div v-if="order" class="kj-card pay-card">
        <div class="pay-head">
          <el-icon :size="42" color="#0e9f6e"><Wallet /></el-icon>
          <h1>收银台</h1>
          <p class="kj-muted">订单号:{{ order.orderNo }}</p>
        </div>

        <div class="pay-body">
          <div class="pay-row">
            <span>套餐</span>
            <span>{{ order.packageList?.[0]?.name }}</span>
          </div>
          <div class="pay-row">
            <span>门店</span>
            <span>{{ order.storeName }}</span>
          </div>
          <div class="pay-row">
            <span>预约</span>
            <span>{{ order.appointmentDate || '—' }} {{ order.appointmentSlot }}</span>
          </div>
          <div class="pay-row">
            <span>优惠</span>
            <span style="color: #dc2626">-¥{{ order.discount || 0 }}</span>
          </div>
          <div class="hr" />
          <div class="pay-row">
            <span>应付金额</span>
            <span class="kj-price" style="font-size: 26px">¥{{ order.amount }}</span>
          </div>
        </div>

        <el-alert
          v-if="order.status !== '待支付'"
          type="success"
          :closable="false"
          show-icon
          :title="`订单状态:${order.status}`"
          style="margin-bottom: 14px"
        />

        <div class="pay-actions">
          <el-button size="large" @click="$router.push('/orders')">稍后支付</el-button>
          <el-button
            type="primary"
            size="large"
            :loading="paying"
            :disabled="order.status !== '待支付'"
            @click="onPay"
          >
            确认支付 ¥{{ order.amount }}
          </el-button>
        </div>

        <p class="kj-muted" style="text-align: center; margin-top: 14px; font-size: 12px">
          本页为模拟支付网关(教学演示),不涉及真实资金。回调幂等由后端 uk_trade_no 保证。
        </p>
      </div>
    </div>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Wallet } from '@element-plus/icons-vue'
import { getOrder, payOrder } from '@/api/order'

const route = useRoute()
const router = useRouter()

const loading = ref(false)
const paying = ref(false)
const order = ref(null)

async function load() {
  loading.value = true
  try {
    order.value = await getOrder(route.params.orderNo)
  } finally {
    loading.value = false
  }
}

async function onPay() {
  paying.value = true
  try {
    await payOrder(order.value.orderNo)
    ElMessage.success('支付成功')
    order.value.status = '已支付'
    // 支付成功后去「我的订单」继续约号
    setTimeout(() => router.push('/orders'), 700)
  } finally {
    paying.value = false
  }
}

onMounted(load)
</script>

<style scoped>
.pay-wrap { display: flex; justify-content: center; padding-top: 20px; }
.pay-card { width: 100%; max-width: 520px; padding: 28px; }
.pay-head { text-align: center; margin-bottom: 22px; }
.pay-head h1 { font-size: 20px; margin: 8px 0 4px; }
.pay-body { margin-bottom: 18px; }
.pay-row { display: flex; justify-content: space-between; padding: 8px 0; font-size: 14px; }
.hr { height: 1px; background: var(--kj-line); margin: 10px 0; }
.pay-actions { display: flex; gap: 12px; }
.pay-actions .el-button { flex: 1; }
</style>
