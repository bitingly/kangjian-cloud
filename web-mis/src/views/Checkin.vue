<template>
  <div class="kj-container">
    <h1 class="kj-page-title">签到接待</h1>
    <p class="kj-page-sub">输入顾客的 6 位签到码核销,核对姓名和套餐后提交,成功后自动生成排队号并进入叫号队列</p>

    <el-row :gutter="14">
      <el-col :xs="24" :md="9">
        <div class="kj-card kj-mb">
          <div class="kj-card-head"><span>核销签到</span></div>
          <div class="kj-card-body">
            <el-input
              v-model="code"
              placeholder="输入 6 位签到码,如 124616"
              size="large"
              clearable
              @keyup.enter="onCheckin"
            >
              <template #prefix><el-icon><Stamp /></el-icon></template>
            </el-input>
            <el-button type="primary" size="large" style="width: 100%; margin-top: 12px" :loading="checking" @click="onCheckin">
              确认核销
            </el-button>

            <el-alert v-if="last" type="success" :closable="false" show-icon style="margin-top: 14px">
              <template #title>核销成功:{{ last.customerName }}</template>
              <div style="font-size: 13px; margin-top: 4px">
                {{ last.packageName }} · 队列号 <b style="color: #dc2626">{{ last.queueNo }}</b>
              </div>
            </el-alert>

            <div v-if="tips.length" class="tip-box">
              <div class="tip-title">今日待签到(点击填入)</div>
              <div class="tip-codes">
                <el-tag v-for="c in tips" :key="c" effect="plain" style="cursor: pointer" @click="code = c">{{ c }}</el-tag>
              </div>
            </div>
          </div>
        </div>
      </el-col>

      <el-col :xs="24" :md="15">
        <div class="kj-card">
          <div class="kj-card-head">
            <span>今日待签到 / 已签到</span>
            <el-button text type="primary" @click="$router.push('/queue/screen')">去叫号大屏</el-button>
          </div>
          <el-table v-loading="loading" :data="rows">
            <el-table-column prop="customerName" label="客户" width="110" />
            <el-table-column prop="phone" label="手机号" width="140">
              <template #default="{ row }"><span class="kj-mono">{{ maskPhone(row.phone) }}</span></template>
            </el-table-column>
            <el-table-column prop="packageName" label="套餐" min-width="170" />
            <el-table-column prop="checkinCode" label="签到码" width="100">
              <template #default="{ row }"><el-tag size="small" effect="plain">{{ row.checkinCode }}</el-tag></template>
            </el-table-column>
            <el-table-column prop="queueNo" label="排队号" width="90">
              <template #default="{ row }"><span class="kj-mono">{{ row.queueNo || '-' }}</span></template>
            </el-table-column>
            <el-table-column prop="checkinTime" label="签到时间" width="130" />
            <el-table-column label="状态" width="110">
              <template #default="{ row }">
                <el-tag :type="statusType(row.status)" effect="light">{{ row.status }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="110">
              <template #default="{ row }">
                <el-button v-if="row.status === '待签到'" text type="primary" size="small" @click="code = row.checkinCode; onCheckin()">核销</el-button>
                <span v-else class="kj-muted">已签到</span>
              </template>
            </el-table-column>
          </el-table>
        </div>
      </el-col>
    </el-row>
  </div>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { Stamp } from '@element-plus/icons-vue'
import * as crud from '@/api/crud'
import { doCheckin } from '@/api/admin'
import { maskPhone, statusType } from '@/utils/format'

const code = ref('')
const checking = ref(false)
const loading = ref(false)
const rows = ref([])
const last = ref(null)
// 待签到的行直接给出 6 位签到码,点一下填进输入框,不用手敲
const tips = computed(() =>
  rows.value.filter((r) => r.status === '待签到').map((r) => r.checkinCode).filter(Boolean).slice(0, 4),
)

async function load() {
  loading.value = true
  try {
    const res = await crud.list('checkin', { page: 1, size: 50 })
    rows.value = res.list || []
  } finally {
    loading.value = false
  }
}

async function onCheckin() {
  if (!code.value) return ElMessage.warning('请输入签到码')
  checking.value = true
  try {
    last.value = await doCheckin(code.value.trim())
    ElMessage.success('核销成功,已加入叫号队列')
    code.value = ''
    load()
  } catch (e) {
    /* 已统一提示 */
  } finally {
    checking.value = false
  }
}

onMounted(load)
</script>

<style scoped>
.tip-box { margin-top: 18px; padding-top: 14px; border-top: 1px dashed #e5e7eb; }
.tip-title { font-size: 12.5px; color: var(--kj-text-2); margin-bottom: 8px; }
.tip-codes { display: flex; flex-wrap: wrap; gap: 8px; }
</style>
