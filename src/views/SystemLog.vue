<template>
  <CrudTable
    domain="log"
    title="操作日志"
    sub="系统管理 → 操作日志(只增不改),对应 sys_oper_log 表。工欲善其事:线上排查先看这里"
    :columns="columns"
    :status-options="['成功', '失败']"
    placeholder="账号 / 模块 / 接口"
    readonly
  />
</template>

<script setup>
import CrudTable from '@/components/CrudTable.vue'

const columns = [
  { prop: 'id', label: 'ID', width: 70 },
  { prop: 'username', label: '操作人', width: 120 },
  { prop: 'module', label: '模块', width: 130 },
  { prop: 'action', label: '操作', width: 110 },
  { prop: 'method', label: '方法', width: 80 },
  { prop: 'url', label: '接口', minWidth: 220 },
  { prop: 'ip', label: 'IP', width: 130 },
  { prop: 'costMs', label: '耗时(ms)', width: 110 },
  { prop: 'status', label: '结果', width: 100, tag: true },
  { prop: 'createTime', label: '时间', width: 170 },
]
</script>
