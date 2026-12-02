<template>
  <div class="kj-container">
    <h1 class="kj-page-title">预约管理</h1>
    <p class="kj-page-sub">按日期 / 门店 / 状态筛选预约,对应 app_appointment 表</p>

    <div class="kj-card">
      <div class="kj-filter">
        <el-date-picker v-model="q.date" type="date" value-format="YYYY-MM-DD" placeholder="预约日期" style="width: 160px" @change="load" />
        <el-select v-model="q.storeName" placeholder="门店" clearable style="width: 170px" @change="load">
          <el-option v-for="s in stores" :key="s.id" :label="s.name" :value="s.name" />
        </el-select>
        <el-select v-model="q.status" placeholder="状态" clearable style="width: 130px" @change="load">
          <el-option v-for="s in ['待签到', '已签到', '已完成', '已取消']" :key="s" :label="s" :value="s" />
        </el-select>
        <el-input v-model="q.keyword" placeholder="客户 / 订单号" clearable style="width: 200px" @keyup.enter="load" @clear="load" />
        <el-button type="primary" @click="load">查询</el-button>
        <el-button @click="reset">重置</el-button>
      </div>

      <el-table v-loading="loading" :data="rows">
        <el-table-column prop="orderNo" label="订单号" width="170">
          <template #default="{ row }"><span class="kj-mono">{{ row.orderNo }}</span></template>
        </el-table-column>
        <el-table-column prop="customerName" label="客户" width="110" />
        <el-table-column prop="phone" label="手机号" width="140">
          <template #default="{ row }"><span class="kj-mono">{{ maskPhone(row.phone) }}</span></template>
        </el-table-column>
        <el-table-column prop="packageName" label="套餐" min-width="170" />
        <el-table-column prop="storeName" label="门店" width="150" />
        <el-table-column label="预约时间" width="190">
          <template #default="{ row }">{{ row.date }} {{ row.timeSlot }}</template>
        </el-table-column>
        <el-table-column prop="checkinCode" label="签到码" width="100">
          <template #default="{ row }"><el-tag size="small" effect="plain">{{ row.checkinCode }}</el-tag></template>
        </el-table-column>
        <el-table-column prop="queueNo" label="排队号" width="90">
          <template #default="{ row }"><span class="kj-mono">{{ row.queueNo || '-' }}</span></template>
        </el-table-column>
        <el-table-column label="状态" width="110">
          <template #default="{ row }">
            <el-tag :type="statusType(row.status)" effect="light">{{ row.status }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="120" fixed="right">
          <template #default="{ row }">
            <el-button v-if="row.status === '待签到'" text type="primary" size="small" @click="onCheckin(row)">核销签到</el-button>
            <span v-else class="kj-muted">—</span>
          </template>
        </el-table-column>
      </el-table>

      <div class="kj-pager">
        <el-pagination v-model:current-page="q.page" v-model:page-size="q.size" :total="total"
          :page-sizes="[10, 20, 50]" layout="total, sizes, prev, pager, next" @change="load" />
      </div>
    </div>
  </div>
</template>

<script setup>
import { ref, reactive, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import * as crud from '@/api/crud'
import { doCheckin } from '@/api/admin'
import { maskPhone, statusType } from '@/utils/format'

const loading = ref(false)
const rows = ref([])
const total = ref(0)
const stores = ref([])
const q = reactive({ page: 1, size: 10, keyword: '', status: '', date: '', storeName: '' })

async function load() {
  loading.value = true
  try {
    const res = await crud.list('appointment', { ...q })
    rows.value = res.list || []
    total.value = res.total || 0
  } finally {
    loading.value = false
  }
}

function reset() {
  Object.assign(q, { page: 1, keyword: '', status: '', date: '', storeName: '' })
  load()
}

async function onCheckin(row) {
  await doCheckin(row.checkinCode)
  ElMessage.success(`已核销签到,已加入叫号队列`)
  load()
}

onMounted(async () => {
  load()
  // 门店下拉必须来自真实数据,写死的名字一旦和库里不一致,按门店筛选永远是空
  const res = await crud.list('store', { page: 1, size: 100 })
  stores.value = res.list || []
})
</script>
