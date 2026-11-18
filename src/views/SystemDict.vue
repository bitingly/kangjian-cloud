<template>
  <CrudTable
    domain="dict"
    title="字典管理"
    sub="系统管理 → 字典(订单状态、预约状态等枚举),对应 sys_dict_type / sys_dict_data 表"
    :columns="columns"
    :status-options="['启用', '停用']"
    placeholder="字典类型 / 名称"
  />
</template>

<script setup>
import CrudTable from '@/components/CrudTable.vue'

const columns = [
  { prop: 'id', label: 'ID', width: 70, form: false },
  { prop: 'dictType', label: '字典类型', minWidth: 170 },
  { prop: 'dictName', label: '字典名称', minWidth: 150 },
  { prop: 'dataCount', label: '数据项', width: 100, form: false },
  { prop: 'status', label: '状态', width: 100, tag: true, options: ['启用', '停用'] },
  { prop: 'updatedAt', label: '更新时间', width: 130, form: false },
]
</script>
