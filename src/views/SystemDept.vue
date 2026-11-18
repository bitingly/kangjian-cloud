<template>
  <CrudTable
    domain="dept"
    title="部门管理"
    sub="系统管理 → 部门 / 机构树(总部 → 门店 → 科室),对应 sys_dept 表"
    :columns="columns"
    :status-options="['启用', '停用']"
    placeholder="部门名称 / 负责人"
  />
</template>

<script setup>
import CrudTable from '@/components/CrudTable.vue'

const columns = [
  { prop: 'id', label: 'ID', width: 70, form: false },
  { prop: 'deptName', label: '部门名称', minWidth: 150 },
  { prop: 'parentName', label: '上级部门', width: 140, form: false },
  { prop: 'leader', label: '负责人', width: 120 },
  { prop: 'phone', label: '联系电话', width: 160 },
  { prop: 'userCount', label: '人数', width: 80, form: false },
  { prop: 'sort', label: '排序', width: 80, number: true },
  { prop: 'status', label: '状态', width: 100, tag: true, options: ['启用', '停用'] },
]
</script>
