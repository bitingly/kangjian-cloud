<template>
  <CrudTable
    domain="user"
    title="员工管理"
    sub="管理端员工账号,对应 sys_user 表;角色决定这个人能看到哪些菜单、能改哪些数据"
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
  // 角色名逗号分隔,后端按「先删后插」重建 sys_user_role;不填 = 没有任何管理端权限
  { prop: 'roleNames', label: '角色(逗号分隔)', minWidth: 170 },
  { prop: 'phone', label: '手机号', width: 150, mask: 'phone' },
  { prop: 'status', label: '状态', width: 100, tag: true, options: ['启用', '停用'] },
  { prop: 'lastLoginTime', label: '最后登录', width: 160, form: false },
]
</script>
