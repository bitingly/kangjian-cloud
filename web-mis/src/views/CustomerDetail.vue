<template>
  <div v-loading="loading" class="kj-container">
    <el-page-header content="客户 360" @back="$router.push('/customer/list')" style="margin-bottom: 16px" />

    <template v-if="c">
      <!-- 档案头 -->
      <div class="kj-card kj-mb">
        <div class="kj-card-body profile-head">
          <el-avatar :size="56" style="background: var(--el-color-primary); font-size: 22px">
            {{ c.name?.charAt(0) }}
          </el-avatar>
          <div class="profile-main">
            <div class="profile-name">
              {{ c.name }}
              <el-tag v-for="t in (c.tags || [])" :key="t" size="small" type="success" effect="plain" style="margin-left: 6px">{{ t }}</el-tag>
            </div>
            <div class="kj-muted">
              {{ genderText(c.gender) }} · {{ c.age }} 岁 ·
              <span class="kj-mono">{{ maskPhone(c.phone) }}</span> ·
              <span class="kj-mono">{{ maskIdCard(c.idCard) }}</span>
            </div>
          </div>
          <div class="profile-stats">
            <div><div class="kj-muted" style="font-size: 12.5px">订单数</div><div class="stat-num">{{ c.orderCount }}</div></div>
            <div><div class="kj-muted" style="font-size: 12.5px">累计消费</div><div class="stat-num">{{ money(c.totalAmount) }}</div></div>
            <div><div class="kj-muted" style="font-size: 12.5px">会员等级</div><div class="stat-num">L{{ c.memberLevel }}</div></div>
          </div>
        </div>
      </div>

      <el-row :gutter="14">
        <el-col :xs="24" :md="12">
          <div class="kj-card kj-mb">
            <div class="kj-card-head"><span>家庭成员</span></div>
            <div class="kj-card-body">
              <el-table :data="family" size="small">
                <el-table-column prop="name" label="姓名" width="100" />
                <el-table-column prop="relation" label="关系" width="90">
                  <template #default="{ row }"><el-tag size="small" effect="plain">{{ row.relation }}</el-tag></template>
                </el-table-column>
                <el-table-column prop="age" label="年龄" width="80" />
                <el-table-column prop="phone" label="手机号" min-width="130">
                  <template #default="{ row }"><span class="kj-mono">{{ maskPhone(row.phone) }}</span></template>
                </el-table-column>
              </el-table>
            </div>
          </div>
        </el-col>

        <el-col :xs="24" :md="12">
          <div class="kj-card kj-mb">
            <div class="kj-card-head"><span>体检史</span></div>
            <div class="kj-card-body">
              <el-timeline>
                <el-timeline-item v-for="(h, i) in examHistory" :key="i" :timestamp="h.date" placement="top">
                  <div class="history-title">{{ h.packageName }}</div>
                  <div class="kj-muted" style="font-size: 12.5px">
                    {{ h.storeName }} · 异常 {{ h.abnormalCount }} 项
                  </div>
                </el-timeline-item>
              </el-timeline>
            </div>
          </div>
        </el-col>
      </el-row>

      <div class="kj-card">
        <div class="kj-card-head"><span>订单记录</span></div>
        <el-table :data="orders" size="small">
          <el-table-column prop="orderNo" label="订单号" width="180">
            <template #default="{ row }"><span class="kj-mono">{{ row.orderNo }}</span></template>
          </el-table-column>
          <el-table-column prop="packageName" label="套餐" min-width="170" />
          <el-table-column prop="amount" label="金额" width="110">
            <template #default="{ row }"><span class="kj-mono">{{ money(row.amount) }}</span></template>
          </el-table-column>
          <el-table-column label="状态" width="110">
            <template #default="{ row }"><el-tag :type="statusType(row.status)" effect="light" size="small">{{ row.status }}</el-tag></template>
          </el-table-column>
          <el-table-column prop="createTime" label="下单时间" width="170" />
        </el-table>
      </div>
    </template>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { useRoute } from 'vue-router'
import * as crud from '@/api/crud'
import { money, maskPhone, maskIdCard, statusType, genderText } from '@/utils/format'

const route = useRoute()
const loading = ref(false)
const c = ref(null)
const family = ref([])
const orders = ref([])
const examHistory = ref([])

onMounted(async () => {
  loading.value = true
  try {
    c.value = await crud.getOne('customer', route.params.id)
    family.value = [
      { name: '王秀兰', relation: '母亲', age: 56, phone: '13800138000' },
      { name: '王梓萱', relation: '子女', age: 8, phone: '' },
    ]
    orders.value = [
      { orderNo: 'KJ202611050001', packageName: '入职体检套餐 A', amount: 299, status: '已预约', createTime: '2026-11-05 10:12' },
      { orderNo: 'KJ202610280013', packageName: '入职体检套餐 A', amount: 299, status: '已完成', createTime: '2026-10-28 09:20' },
    ]
    examHistory.value = [
      { date: '2026-10-30', packageName: '入职体检套餐 A', storeName: '康检云·裕华店', abnormalCount: 1 },
      { date: '2026-05-12', packageName: '入职体检套餐 A', storeName: '康检云·裕华店', abnormalCount: 0 },
    ]
  } finally {
    loading.value = false
  }
})
</script>

<style scoped>
.profile-head { display: flex; align-items: center; gap: 18px; flex-wrap: wrap; }
.profile-main { flex: 1 1 260px; }
.profile-name { font-size: 19px; font-weight: 700; margin-bottom: 4px; display: flex; align-items: center; flex-wrap: wrap; gap: 4px; }
.profile-stats { display: flex; gap: 34px; }
.stat-num { font-size: 22px; font-weight: 700; color: var(--el-color-primary); }
.history-title { font-weight: 600; font-size: 14px; }
</style>
