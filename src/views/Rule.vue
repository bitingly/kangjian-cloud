<template>
  <CrudTable
    domain="rule"
    title="定价规则(QLExpress)"
    sub="营销中心 → 定价规则:脚本存库、按 priority 执行、热更新。对应 mkt_rule 表"
    :columns="columns"
    :status-options="['启用', '停用']"
    placeholder="规则编码 / 名称"
  />
</template>

<script setup>
import CrudTable from '@/components/CrudTable.vue'

const columns = [
  { prop: 'id', label: 'ID', width: 70, form: false },
  { prop: 'ruleCode', label: '规则编码', width: 170 },
  { prop: 'ruleName', label: '规则名称', minWidth: 160 },
  { prop: 'priority', label: '优先级', width: 100, number: true },
  { prop: 'scope', label: '范围', width: 100, options: ['全局', '门店'] },
  { prop: 'script', label: 'QLExpress 脚本', minWidth: 320, textarea: true },
  { prop: 'status', label: '状态', width: 100, tag: true, options: ['启用', '停用'] },
  { prop: 'updatedAt', label: '更新时间', width: 120, form: false },
]
</script>
