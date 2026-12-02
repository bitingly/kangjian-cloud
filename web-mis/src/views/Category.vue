<template>
  <CrudTable
    domain="category"
    title="分类管理"
    sub="体检套餐分类(商品中心 → 分类),对应 pms_category 表"
    :columns="columns"
    :status-options="['启用', '停用']"
    placeholder="分类名称 / 编码"
  />
</template>

<script setup>
import CrudTable from '@/components/CrudTable.vue'

const columns = [
  { prop: 'id', label: 'ID', width: 70, form: false },
  { prop: 'name', label: '分类名称', minWidth: 140 },
  { prop: 'code', label: '分类编码', minWidth: 140 },
  { prop: 'sort', label: '排序', width: 90, number: true },
  { prop: 'packageCount', label: '套餐数', width: 90, form: false },
  { prop: 'status', label: '状态', width: 100, tag: true, options: ['启用', '停用'] },
]
</script>
