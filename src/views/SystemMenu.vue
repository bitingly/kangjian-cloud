<template>
  <CrudTable
    domain="menu"
    title="菜单管理"
    sub="系统管理 → 菜单(目录 / 菜单 / 按钮 + 权限码),对应 sys_menu 表"
    :columns="columns"
    :status-options="['启用', '停用']"
    placeholder="菜单名称 / 权限码"
  />
</template>

<script setup>
import CrudTable from '@/components/CrudTable.vue'

const columns = [
  { prop: 'id', label: 'ID', width: 70, form: false },
  { prop: 'menuName', label: '菜单名称', minWidth: 140 },
  { prop: 'parentName', label: '上级菜单', width: 130, form: false },
  { prop: 'type', label: '类型', width: 100, options: ['目录', '菜单', '按钮'] },
  { prop: 'path', label: '路由地址', minWidth: 170 },
  { prop: 'perms', label: '权限标识', minWidth: 170 },
  { prop: 'sort', label: '排序', width: 80, number: true },
  { prop: 'status', label: '状态', width: 100, tag: true, options: ['启用', '停用'] },
]
</script>
