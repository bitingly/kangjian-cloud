<template>
  <CrudTable
    domain="activity"
    title="活动管理"
    sub="营销中心 → 活动,对应 mkt_activity 表"
    :columns="columns"
    :status-options="['进行中', '未开始', '已结束']"
    placeholder="活动名称"
  />
</template>

<script setup>
import CrudTable from '@/components/CrudTable.vue'

const columns = [
  { prop: 'id', label: 'ID', width: 70, form: false },
  { prop: 'name', label: '活动名称', minWidth: 180 },
  { prop: 'type', label: '活动类型', width: 130, options: ['限时折扣', '套餐立减', '满减活动'] },
  { prop: 'scope', label: '适用范围', width: 140 },
  { prop: 'startTime', label: '开始时间', width: 120 },
  { prop: 'endTime', label: '结束时间', width: 120 },
  { prop: 'status', label: '状态', width: 110, tag: true, options: ['进行中', '未开始', '已结束'] },
]
</script>
