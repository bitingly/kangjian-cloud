<template>
  <CrudTable
    domain="audit"
    title="审计日志"
    sub="系统管理 → 字段级审计(AOP + 反射 diff,只增不改),对应 sys_audit_log 表 —— 面试亮点之二"
    :columns="columns"
    placeholder="表名 / 字段 / 操作人"
    readonly
  />
</template>

<script setup>
import CrudTable from '@/components/CrudTable.vue'

const columns = [
  { prop: 'id', label: 'ID', width: 70 },
  { prop: 'tableName', label: '数据表', width: 140 },
  { prop: 'bizId', label: '业务ID', width: 90 },
  { prop: 'fieldName', label: '字段', width: 130 },
  { prop: 'oldValue', label: '旧值', minWidth: 200 },
  { prop: 'newValue', label: '新值', minWidth: 200 },
  { prop: 'operName', label: '操作人', width: 130 },
  { prop: 'operTime', label: '操作时间', width: 170 },
]
</script>
