<template>
  <div class="kj-container">
    <h1 class="kj-page-title">数据看板</h1>
    <p class="kj-page-sub">聚合查询:订单量、收入、到检率、套餐排行 —— 后端注意加缓存与索引,避免全表扫描</p>

    <!-- 概览 -->
    <div class="kj-stat-row kj-mb">
      <div class="kj-stat">
        <div class="kj-stat-label">累计订单</div>
        <div class="kj-stat-num">{{ ov.totalOrders }}</div>
      </div>
      <div class="kj-stat">
        <div class="kj-stat-label">累计收入</div>
        <div class="kj-stat-num">{{ money(ov.totalAmount) }}</div>
      </div>
      <div class="kj-stat">
        <div class="kj-stat-label">累计客户</div>
        <div class="kj-stat-num">{{ ov.totalCustomers }}</div>
      </div>
      <div class="kj-stat">
        <div class="kj-stat-label">到检率</div>
        <div class="kj-stat-num">{{ ov.checkinRate }}%</div>
      </div>
      <div class="kj-stat">
        <div class="kj-stat-label">客单价</div>
        <div class="kj-stat-num">{{ money(ov.avgOrderAmount) }}</div>
      </div>
    </div>

    <el-row :gutter="14">
      <el-col :xs="24" :md="12">
        <div class="kj-card kj-mb">
          <div class="kj-card-head"><span>近 6 个月收入趋势</span></div>
          <div class="kj-card-body"><div ref="trendRef" style="height: 280px"></div></div>
        </div>
      </el-col>
      <el-col :xs="24" :md="12">
        <div class="kj-card kj-mb">
          <div class="kj-card-head"><span>套餐销量 TOP3</span></div>
          <div class="kj-card-body"><div ref="rankRef" style="height: 280px"></div></div>
        </div>
      </el-col>
    </el-row>

    <el-row :gutter="14">
      <el-col :xs="24" :md="12">
        <div class="kj-card">
          <div class="kj-card-head"><span>门店对比</span></div>
          <div class="kj-card-body"><div ref="storeRef" style="height: 260px"></div></div>
        </div>
      </el-col>
      <el-col :xs="24" :md="12">
        <div class="kj-card">
          <div class="kj-card-head"><span>套餐销售明细</span></div>
          <el-table :data="rank" size="small">
            <el-table-column type="index" label="#" width="50" />
            <el-table-column prop="name" label="套餐" min-width="170" />
            <el-table-column prop="count" label="销量" width="90" />
            <el-table-column label="销售额" width="130">
              <template #default="{ row }"><span class="kj-mono">{{ money(row.amount) }}</span></template>
            </el-table-column>
          </el-table>
        </div>
      </el-col>
    </el-row>
  </div>
</template>

<script setup>
import { ref, onMounted, onBeforeUnmount } from 'vue'
import * as echarts from 'echarts'
import { getStatsOverview, getStatsDetail } from '@/api/admin'
import { money } from '@/utils/format'

const ov = ref({ totalOrders: 0, totalAmount: 0, totalCustomers: 0, checkinRate: 0, avgOrderAmount: 0 })
const rank = ref([])
const storeRank = ref([])
const monthTrend = ref({ months: [], amounts: [] })

const trendRef = ref(null)
const rankRef = ref(null)
const storeRef = ref(null)
let charts = []

const GREEN = '#0e9f6e'
const axisLabel = { color: '#6b7280' }
const splitLine = { lineStyle: { color: '#f0f2f5' } }

function render() {
  const c1 = echarts.init(trendRef.value)
  c1.setOption({
    tooltip: { trigger: 'axis' },
    grid: { left: 60, right: 20, top: 24, bottom: 30 },
    xAxis: { type: 'category', data: monthTrend.value.months, axisLabel, axisLine: { lineStyle: { color: '#d8dee6' } } },
    yAxis: { type: 'value', axisLabel, splitLine },
    series: [{
      type: 'line', smooth: true, data: monthTrend.value.amounts,
      symbolSize: 8, lineStyle: { width: 3, color: GREEN },
      itemStyle: { color: GREEN },
      areaStyle: { color: new echarts.graphic.LinearGradient(0, 0, 0, 1, [
        { offset: 0, color: 'rgba(14,159,110,.28)' },
        { offset: 1, color: 'rgba(14,159,110,0)' },
      ]) },
      label: { show: true, position: 'top', color: GREEN, fontSize: 11 },
    }],
  })

  const c2 = echarts.init(rankRef.value)
  c2.setOption({
    tooltip: { trigger: 'axis', axisPointer: { type: 'shadow' } },
    grid: { left: 20, right: 30, top: 20, bottom: 20, containLabel: true },
    xAxis: { type: 'value', axisLabel, splitLine },
    yAxis: { type: 'category', data: rank.value.map((r) => r.name), axisLabel, axisLine: { lineStyle: { color: '#d8dee6' } } },
    series: [{
      type: 'bar', data: rank.value.map((r) => r.count), barWidth: 16,
      itemStyle: { color: GREEN, borderRadius: [0, 8, 8, 0] },
      label: { show: true, position: 'right', color: GREEN, fontSize: 11 },
    }],
  })

  const c3 = echarts.init(storeRef.value)
  c3.setOption({
    tooltip: { trigger: 'item' },
    legend: { bottom: 0, textStyle: { color: '#6b7280' } },
    series: [{
      type: 'pie', radius: ['42%', '66%'], center: ['50%', '45%'],
      itemStyle: { borderWidth: 3, borderColor: '#fff' },
      label: { formatter: '{b}\n{c} 单' },
      data: storeRank.value.map((s, i) => ({ name: s.name, value: s.count, itemStyle: { color: i ? '#4dba94' : GREEN } })),
    }],
  })

  charts = [c1, c2, c3]
}

function resize() { charts.forEach((c) => c.resize()) }

onMounted(async () => {
  ov.value = await getStatsOverview()
  const detail = await getStatsDetail()
  rank.value = detail.packageRank || []
  storeRank.value = detail.storeRank || []
  monthTrend.value = detail.monthTrend || { months: [], amounts: [] }
  render()
  window.addEventListener('resize', resize)
})

onBeforeUnmount(() => {
  window.removeEventListener('resize', resize)
  charts.forEach((c) => c.dispose())
})
</script>
