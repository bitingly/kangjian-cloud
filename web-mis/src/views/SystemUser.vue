<template>
  <CrudTable
    domain="user"
    title="员工管理"
    sub="管理端员工账号,对应 sys_user 表"
    :columns="columns"
    :status-options="['启用', '停用']"
    placeholder="账号 / 姓名"
  />
</template>

<script setup>
import CrudTable from '@/components/CrudTable.vue'

const columns = [
  { prop: 'id', label: 'ID', width: 70, form: false },
  { prop: 'username', label: '账号', width: 140 },
  { prop: 'realName', label: '姓名', width: 120 },
  { prop: 'phone', label: '手机号', width: 150, mask: 'phone' },
  { prop: 'status', label: '状态', width: 100, tag: true, options: ['启用', '停用'] },
  { prop: 'lastLoginTime', label: '最后登录', width: 160, form: false },
]
</script>
