<template>
  <div class="kj-container">
    <h1 class="kj-page-title">工作台</h1>
    <p class="kj-page-sub">{{ today }} · 欢迎回来,{{ user.realName }}</p>

    <!-- 今日统计 -->
    <div class="kj-stat-row kj-mb">
      <div class="kj-stat">
        <div class="kj-stat-label">今日订单</div>
        <div class="kj-stat-num">{{ d.todayOrders }}</div>
      </div>
      <div class="kj-stat">
        <div class="kj-stat-label">今日收入</div>
        <div class="kj-stat-num">{{ money(d.todayAmount) }}</div>
      </div>
      <div class="kj-stat">
        <div class="kj-stat-label">今日预约</div>
        <div class="kj-stat-num">{{ d.todayAppointments }}</div>
      </div>
      <div class="kj-stat">
        <div class="kj-stat-label">已签到 / 在检</div>
        <div class="kj-stat-num warn">{{ d.checkedIn }} / {{ d.inExam }}</div>
      </div>
      <div class="kj-stat">
        <div class="kj-stat-label">待出报告</div>
        <div class="kj-stat-num danger">{{ d.pendingReports }}</div>
      </div>
    </div>

    <el-row :gutter="14">
      <!-- 近一周订单趋势 -->
      <el-col :xs="24" :md="15">
        <div class="kj-card kj-mb">
          <div class="kj-card-head"><span>近 7 日订单量</span></div>
          <div class="kj-card-body">
            <div ref="chartRef" style="height: 260px"></div>
          </div>
        </div>
      </el-col>

      <!-- 快捷入口 -->
      <el-col :xs="24" :md="9">
        <div class="kj-card">
          <div class="kj-card-head"><span>快捷入口</span></div>
          <div class="kj-card-body quick-grid">
            <div v-for="q in quickEntries" :key="q.path" class="quick-item" @click="$router.push(q.path)">
              <el-icon :size="22"><component :is="q.icon" /></el-icon>
              <span>{{ q.label }}</span>
            </div>
          </div>
        </div>
      </el-col>
    </el-row>

    <!-- 待办提醒 -->
    <div class="kj-card kj-mt">
      <div class="kj-card-head"><span>今日待办</span></div>
      <div class="kj-card-body">
        <el-alert type="warning" :closable="false" show-icon title="有 2 份报告生成中,可到「报告中心」重试或查看状态" style="margin-bottom: 10px" />
        <el-alert type="info" :closable="false" show-icon title="裕华店 08:30-09:30 时段号源已约满(10/10),建议加开时段" style="margin-bottom: 10px" />
        <el-alert type="success" :closable="false" show-icon title="今日已有 9 位客户签到,队列正常" />
      </div>
    </div>
  </div>
</template>

<script setup>
import { ref, onMounted, onBeforeUnmount } from 'vue'
import * as echarts from 'echarts'
import { getDashboard } from '@/api/admin'
import { money } from '@/utils/format'
import { useUserStore } from '@/store/user'

const user = useUserStore()
const d = ref({ weekDates: [], weekTrend: [], todayOrders: 0, todayAmount: 0, todayAppointments: 0, checkedIn: 0, inExam: 0, pendingReports: 0 })
const today = new Date().toLocaleDateString('zh-CN', { year: 'numeric', month: 'long', day: 'numeric', weekday: 'long' })

const quickEntries = [
  { path: '/appointment/list', label: '预约管理', icon: 'Calendar' },
  { path: '/checkin', label: '签到接待', icon: 'Stamp' },
  { path: '/queue/screen', label: '叫号大屏', icon: 'Monitor' },
  { path: '/doctor/workbench', label: '医生工作站', icon: 'FirstAidKit' },
  { path: '/report/list', label: '报告中心', icon: 'Document' },
  { path: '/package/list', label: '套餐管理', icon: 'Goods' },
  { path: '/schedule', label: '排期放号', icon: 'AlarmClock' },
  { path: '/stats', label: '数据看板', icon: 'DataLine' },
]

let chart = null
const chartRef = ref(null)

function renderChart() {
  if (!chartRef.value) return
  chart = echarts.init(chartRef.value)
  chart.setOption({
    tooltip: { trigger: 'axis' },
    grid: { left: 40, right: 20, top: 24, bottom: 30 },
    xAxis: { type: 'category', data: d.value.weekDates, axisLine: { lineStyle: { color: '#d8dee6' } }, axisLabel: { color: '#6b7280' } },
    yAxis: { type: 'value', splitLine: { lineStyle: { color: '#f0f2f5' } }, axisLabel: { color: '#6b7280' } },
    series: [{
      type: 'bar',
      data: d.value.weekTrend,
      barWidth: 22,
      itemStyle: { color: '#0e9f6e', borderRadius: [6, 6, 0, 0] },
      label: { show: true, position: 'top', color: '#0e9f6e', fontSize: 12 },
    }],
  })
}

function resize() { chart?.resize() }

onMounted(async () => {
  const res = await getDashboard()
  d.value = { ...d.value, ...res }
  renderChart()
  window.addEventListener('resize', resize)
})

onBeforeUnmount(() => {
  window.removeEventListener('resize', resize)
  chart?.dispose()
})
</script>

<style scoped>
.quick-grid { display: grid; grid-template-columns: repeat(4, 1fr); gap: 10px; }
.quick-item {
  display: flex; flex-direction: column; align-items: center; gap: 6px;
  padding: 14px 6px; border: 1px solid #eef0f3; border-radius: 8px;
  cursor: pointer; color: #4b5563; font-size: 12.5px; transition: all 0.15s;
}
.quick-item:hover { border-color: var(--el-color-primary-light-5); color: var(--el-color-primary); background: var(--el-color-primary-light-9); }
</style>
