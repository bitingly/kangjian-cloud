<template>
  <div class="kj-container">
    <h1 class="kj-page-title">我的预约</h1>
    <p class="kj-page-sub">到店时出示签到码,前台核销后进入叫号队列(取消预约后订单仍保留,可到「我的订单」重新预约或申请退款)</p>

    <div v-loading="loading">
      <div v-if="list.length" class="appt-list">
        <div v-for="a in list" :key="a.id" class="kj-card appt-card" :class="{ 'is-dim': a.statusText === '已取消' || a.statusText === '已完成' }">
          <div class="appt-main">
            <div class="appt-title">
              {{ a.packageName }}
              <el-tag :type="statusType(a.statusText)" effect="light" size="small">{{ a.statusText }}</el-tag>
            </div>
            <div class="appt-meta">
              <span><el-icon><Calendar /></el-icon> {{ a.examDate }} {{ a.timeSlot }}</span>
              <span><el-icon><Location /></el-icon> {{ a.storeName }}</span>
              <span><el-icon><User /></el-icon> {{ a.memberName }}</span>
            </div>
            <div class="kj-muted kj-mono" style="font-size: 12px">订单号 {{ a.orderNo }}</div>
          </div>

          <div v-if="isActive(a)" class="appt-code">
            <div class="code-label">签到码</div>
            <div class="code-value">{{ a.checkinCode }}</div>
          </div>

          <div class="appt-actions">
            <el-button
          v-if="isActive(a) && !a.checkedIn"
          type="success"
          size="small"
          @click="onCheckin(a)"
        >到店签到</el-button>
        <el-tag v-if="a.checkedIn" type="success" effect="plain" size="small">已签到 {{ a.queueNo }}</el-tag>
        <el-button type="primary" plain size="small" @click="$router.push(`/appointments/${a.id}`)">详情 / 改约</el-button>
            <el-button size="small" @click="$router.push('/reports')">查看报告</el-button>
          </div>
        </div>
      </div>
      <el-empty v-else description="还没有预约" class="kj-empty">
        <el-button type="primary" @click="$router.push('/packages')">去预约体检</el-button>
      </el-empty>
    </div>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { Calendar, Location, User } from '@element-plus/icons-vue'
import { listAppointments, checkinAppointment } from '@/api/appointment'
import { ElMessage } from 'element-plus'
import { statusType } from '@/utils/format'

const loading = ref(false)
const list = ref([])

/**
 * 还"有效"的预约:待体检(0) / 已改约(3)。
 * ★ P1-8:改约成功后后端把 status 置成 3,如果这里只认"待体检",
 *   用户改约后签到码、到店签到按钮会凭空消失,等于不让他体检了。
 */
const ACTIVE_STATUS_TEXT = ['待体检', '已改约']
const isActive = (a) => ACTIVE_STATUS_TEXT.includes(a.statusText)

/** 到店签到:返回后端分配的排队号 */
async function onCheckin(a) {
  const res = await checkinAppointment(a.id)
  // request.js 约定:业务失败不 reject 而是返回 [] —— 不能把失败当成功
  if (Array.isArray(res) || !res?.queueNo) {
    ElMessage.error('签到失败,请刷新后重试')
    return
  }
  a.checkedIn = true
  a.queueNo = res.queueNo
  ElMessage.success(`签到成功,您的排队号 ${res.queueNo}`)
}

onMounted(async () => {
  loading.value = true
  try {
    const res = await listAppointments()
    const raw = Array.isArray(res) ? res : (res?.list || [])
    // ★ 前端兜底:已取消的预约不展示(后端默认也不返回,双保险)
    list.value = raw.filter((a) => a.statusText !== '已取消')
  } finally {
    loading.value = false
  }
})
</script>

<style scoped>
.appt-list { display: flex; flex-direction: column; gap: 14px; }
.appt-card { display: flex; align-items: center; gap: 24px; padding: 18px 20px; flex-wrap: wrap; }
.appt-main { flex: 1 1 300px; }
.appt-title { font-weight: 600; font-size: 15px; display: flex; align-items: center; gap: 8px; margin-bottom: 6px; }
.appt-meta { display: flex; gap: 18px; color: var(--kj-text-2); font-size: 13px; flex-wrap: wrap; margin-bottom: 4px; }
.appt-meta span { display: inline-flex; align-items: center; gap: 4px; }
.appt-code {
  text-align: center; border: 1px dashed var(--el-color-primary-light-5);
  border-radius: 10px; padding: 10px 22px; background: var(--el-color-primary-light-9);
}
.code-label { font-size: 12px; color: var(--kj-text-2); }
.code-value { font-size: 22px; font-weight: 700; letter-spacing: 2px; color: var(--el-color-primary); font-family: ui-monospace, Consolas, monospace; }
.appt-actions { display: flex; gap: 8px; }
/* 已取消/已完成的预约整体置灰,视觉上弱化 */
.appt-card.is-dim { opacity: 0.55; }
.appt-card.is-dim .code-value { color: var(--kj-text-2); }
</style>
