<template>
  <CrudTable
    domain="coupon"
    title="优惠券"
    sub="营销中心 → 优惠券,对应 mkt_coupon 表"
    :columns="columns"
    :status-options="['启用', '停用']"
    placeholder="券名称"
  />
</template>

<script setup>
import CrudTable from '@/components/CrudTable.vue'

const columns = [
  { prop: 'id', label: 'ID', width: 70, form: false },
  { prop: 'name', label: '券名称', minWidth: 180 },
  { prop: 'type', label: '类型', width: 100, options: ['满减', '折扣'] },
  { prop: 'amount', label: '优惠额', width: 100, money: true },
  { prop: 'threshold', label: '门槛', width: 100, money: true },
  { prop: 'total', label: '发放量', width: 100, number: true },
  { prop: 'used', label: '已领', width: 90, form: false },
  { prop: 'startTime', label: '开始时间', width: 120 },
  { prop: 'endTime', label: '结束时间', width: 120 },
  { prop: 'status', label: '状态', width: 100, tag: true, options: ['启用', '停用'] },
]
</script>
