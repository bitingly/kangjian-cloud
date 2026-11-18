<template>
  <CrudTable
    domain="role"
    title="角色管理"
    sub="系统管理 → 角色(RBAC),对应 sys_role / sys_role_menu / sys_role_dept 表"
    :columns="columns"
    :status-options="['启用', '停用']"
    placeholder="角色编码 / 名称"
  />
</template>

<script setup>
import CrudTable from '@/components/CrudTable.vue'

const columns = [
  { prop: 'id', label: 'ID', width: 70, form: false },
  { prop: 'roleCode', label: '角色编码', width: 170 },
  { prop: 'roleName', label: '角色名称', minWidth: 140 },
  { prop: 'menuCount', label: '菜单数', width: 90, form: false },
  { prop: 'userCount', label: '用户数', width: 90, form: false },
  { prop: 'dataScope', label: '数据范围', width: 130, options: ['全部', '本门店'] },
  { prop: 'status', label: '状态', width: 100, tag: true, options: ['启用', '停用'] },
]
</script>
