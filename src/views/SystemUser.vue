<template>
  <CrudTable
    domain="user"
    title="员工管理"
    sub="系统管理 → 员工,对应 sys_user / sys_user_role 表"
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
  { prop: 'deptName', label: '部门', width: 120 },
  { prop: 'phone', label: '手机号', width: 150, mask: 'phone' },
  { prop: 'roleNames', label: '角色', minWidth: 140 },
  { prop: 'status', label: '状态', width: 100, tag: true, options: ['启用', '停用'] },
  { prop: 'lastLoginTime', label: '最后登录', width: 160, form: false },
]
</script>
