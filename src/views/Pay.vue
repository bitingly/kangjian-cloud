<template>
  <div class="kj-container">
    <div v-loading="loading" class="pay-wrap">
      <!-- ★ 空数组是 truthy:v-if="order" 挡不住下单失败时的 [],必须判 orderNo -->
      <div v-if="order?.orderNo" class="kj-card pay-card">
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
          支付由支付宝沙箱处理,付款完成后自动返回。若未跳转请点「稍后支付」到订单页查看状态。
        </p>
      </div>

      <!-- 订单号缺失/查不到时的兜底,别给用户一片空白 -->
      <el-empty v-else-if="!loading" description="订单不存在或订单号有误">
        <el-button type="primary" @click="$router.push('/orders')">去我的订单</el-button>
      </el-empty>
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
    // ★ 支付接口返回的是 PayResult:告诉前端"接下来该做什么",不是一个 boolean
    const res = await payOrder(order.value.orderNo)

    // ① 支付宝电脑网站支付:后端给了一段自动提交的 <form>,要把它插进页面并提交
    if (res?.type === 'FORM' && res.formHtml) {
      const holder = document.createElement('div')
      holder.innerHTML = res.formHtml
      document.body.appendChild(holder)
      const form = holder.querySelector('form')
      if (form) {
        // ★ innerHTML 插入的 <script> 不会执行,所以必须手动 submit
        form.submit()
      } else {
        ElMessage.error('支付表单解析失败,请重试')
      }
      return
    }

    // ② 渠道直接给结果(mock 渠道走这条)
    if (res?.type === 'DONE') {
      if (res.success === false) {
        ElMessage.error('支付失败,请重试')
        return
      }
      ElMessage.success('支付成功')
      order.value.status = '已支付'
      setTimeout(() => router.push('/orders'), 700)
      return
    }

    // ③ 跳转型渠道
    if (res?.type === 'REDIRECT' && res.payUrl) {
      window.location.href = res.payUrl
      return
    }

    ElMessage.warning('支付结果未知,请稍后在订单页查看')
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
