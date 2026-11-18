<template>
  <CrudTable
    domain="store"
    title="门店管理"
    sub="商品中心 → 门店,对应 pms_store 表。数据范围(门店隔离)就靠这里"
    :columns="columns"
    :status-options="['启用', '停用']"
    placeholder="门店名称 / 地址"
  />
</template>

<script setup>
import CrudTable from '@/components/CrudTable.vue'

const columns = [
  { prop: 'id', label: 'ID', width: 70, form: false },
  { prop: 'name', label: '门店名称', minWidth: 170 },
  { prop: 'address', label: '地址', minWidth: 220 },
  { prop: 'phone', label: '电话', width: 160 },
  { prop: 'deptName', label: '所属部门', width: 130, form: false },
  { prop: 'capacity', label: '日容量', width: 100, number: true },
  { prop: 'status', label: '状态', width: 100, tag: true, options: ['启用', '停用'] },
]
</script>
