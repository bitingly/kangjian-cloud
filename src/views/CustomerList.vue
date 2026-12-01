<template>
  <CrudTable
    domain="customer"
    title="客户档案"
    sub="客户中心 → 客户 360:基本档案 + 家庭成员 + 体检史 + 标签,对应 cus_customer 表"
    :columns="columns"
    :status-options="['正常', '停用']"
    placeholder="姓名 / 手机号"
  >
    <template #actions="{ row }">
      <el-button text type="primary" size="small" @click="$router.push(`/customer/${row.id}`)">查看 360</el-button>
    </template>
  </CrudTable>
</template>

<script setup>
import CrudTable from '@/components/CrudTable.vue'
import { genderText } from '@/utils/format'

const columns = [
  { prop: 'id', label: 'ID', width: 70, form: false },
  { prop: 'name', label: '姓名', width: 110 },
  { prop: 'phone', label: '手机号', width: 140, mask: 'phone' },
  { prop: 'idCard', label: '身份证', minWidth: 180, mask: 'idCard' },
  // ★ 后端 gender 是 0未知 / 1男 / 2女,列表显示走 genderText(0 / null 不再被显示成"女")
  { prop: 'gender', label: '性别', width: 80, options: ['男', '女'], format: genderText },
  { prop: 'age', label: '年龄', width: 80, number: true },
  { prop: 'memberLevel', label: '会员等级', width: 110, form: false },
  { prop: 'orderCount', label: '订单数', width: 90, form: false },
  { prop: 'totalAmount', label: '累计消费', width: 120, money: true, form: false },
  { prop: 'lastExamDate', label: '上次体检', width: 130, form: false },
]
</script>
