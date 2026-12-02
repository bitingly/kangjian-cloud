<template>
  <div class="kj-container">
    <h1 class="kj-page-title">排期管理</h1>
    <p class="kj-page-sub">号源模型:门店 × 日期 × 时段 × 套餐 × 容量。防超售靠 pms_schedule 的 booked/capacity + 版本号</p>

    <div class="kj-card">
      <div class="kj-filter">
        <el-date-picker v-model="q.date" type="date" value-format="YYYY-MM-DD" placeholder="日期" style="width: 160px" @change="load" />
        <el-select v-model="q.storeName" placeholder="门店" clearable style="width: 170px" @change="load">
          <el-option v-for="s in stores" :key="s.id" :label="s.name" :value="s.name" />
        </el-select>
        <el-button type="primary" @click="load">查询</el-button>
        <el-button @click="reset">重置</el-button>
        <div style="margin-left: auto">
          <el-button type="primary" @click="dlg.visible = true">
            <el-icon><Plus /></el-icon>&nbsp;批量放号
          </el-button>
        </div>
      </div>

      <el-table v-loading="loading" :data="rows">
        <el-table-column prop="storeName" label="门店" width="160" />
        <el-table-column prop="packageName" label="套餐" min-width="180" />
        <el-table-column prop="date" label="日期" width="130" />
        <el-table-column prop="timeSlot" label="时段" width="150" />
        <el-table-column label="号源" width="220">
          <template #default="{ row }">
            <div class="stock-bar">
              <el-progress
                :percentage="Math.round((row.booked / row.capacity) * 100)"
                :color="row.booked >= row.capacity ? '#dc2626' : '#0e9f6e'"
                :stroke-width="10"
                style="flex: 1"
              />
              <span class="kj-mono" style="width: 66px; text-align: right">
                {{ row.booked }} / {{ row.capacity }}
              </span>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="110">
          <template #default="{ row }">
            <el-tag v-if="row.booked >= row.capacity" type="danger" effect="light" size="small">已约满</el-tag>
            <el-tag v-else type="success" effect="light" size="small">可预约</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="130">
          <template #default="{ row }">
            <el-button text type="primary" size="small" @click="adjust(row)">调整容量</el-button>
          </template>
        </el-table-column>
      </el-table>

      <div class="kj-pager">
        <el-pagination v-model:current-page="q.page" v-model:page-size="q.size" :total="total"
          :page-sizes="[10, 20, 50]" layout="total, sizes, prev, pager, next" @change="load" />
      </div>
    </div>

    <!-- 批量放号 -->
    <el-dialog v-model="dlg.visible" title="批量放号" width="560px">
      <el-alert type="info" :closable="false" show-icon title="按日期范围 × 时段批量生成号源" style="margin-bottom: 14px" />
      <el-form label-width="110px">
        <el-form-item label="门店">
          <el-select v-model="dlg.storeName" style="width: 100%">
            <el-option v-for="s in stores" :key="s.id" :label="s.name" :value="s.name" />
          </el-select>
        </el-form-item>
        <el-form-item label="套餐">
          <el-select v-model="dlg.packageName" style="width: 100%">
            <el-option v-for="p in packages" :key="p.id" :label="p.name" :value="p.name" />
          </el-select>
        </el-form-item>
        <el-form-item label="日期范围">
          <el-date-picker v-model="dlg.range" type="daterange" value-format="YYYY-MM-DD" start-placeholder="开始" end-placeholder="结束" />
        </el-form-item>
        <el-form-item label="时段">
          <el-checkbox-group v-model="dlg.slots">
            <el-checkbox v-for="s in allSlots" :key="s" :label="s">{{ s }}</el-checkbox>
          </el-checkbox-group>
        </el-form-item>
        <el-form-item label="每时段容量">
          <el-input-number v-model="dlg.capacity" :min="1" :max="50" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dlg.visible = false">取消</el-button>
        <el-button type="primary" :loading="dlg.loading" @click="onGenerate">生成号源</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus } from '@element-plus/icons-vue'
import * as crud from '@/api/crud'

const loading = ref(false)
const rows = ref([])
const total = ref(0)
const stores = ref([])
const packages = ref([])
const q = reactive({ page: 1, size: 10, keyword: '', date: '', storeName: '', status: '' })
const allSlots = ['07:30-08:30', '08:30-09:30', '09:30-10:30', '10:30-11:30']
const dlg = reactive({ visible: false, loading: false, storeName: '', packageName: '', range: [], slots: [...allSlots], capacity: 10 })

async function load() {
  loading.value = true
  try {
    const res = await crud.list('schedule', { ...q })
    rows.value = res.list || []
    total.value = res.total || 0
  } finally {
    loading.value = false
  }
}

function reset() {
  Object.assign(q, { page: 1, date: '', storeName: '' })
  load()
}

async function adjust(row) {
  const { value } = await ElMessageBox.prompt('输入新的号源容量', '调整容量', {
    inputValue: String(row.capacity),
    inputPattern: /^\d+$/,
    inputErrorMessage: '请输入数字',
  })
  await crud.update('schedule', row.id, { capacity: Number(value) })
  ElMessage.success('已调整')
  load()
}

async function onGenerate() {
  if (!dlg.storeName) return ElMessage.warning('请选择门店')
  if (!dlg.packageName) return ElMessage.warning('请选择套餐')
  if (!dlg.range?.length) return ElMessage.warning('请选择日期范围')
  dlg.loading = true
  try {
    const days = []
    const start = new Date(dlg.range[0])
    const end = new Date(dlg.range[1])
    for (let d = new Date(start); d <= end; d.setDate(d.getDate() + 1)) {
      days.push(d.toISOString().slice(0, 10))
    }
    let count = 0
    for (const date of days) {
      for (const timeSlot of dlg.slots) {
        await crud.create('schedule', {
          storeName: dlg.storeName,
          packageName: dlg.packageName,
          date,
          timeSlot,
          capacity: dlg.capacity,
          booked: 0,
          status: '启用',
        })
        count++
      }
    }
    ElMessage.success(`已生成 ${count} 条号源`)
    dlg.visible = false
    load()
  } finally {
    dlg.loading = false
  }
}

onMounted(async () => {
  load()
  // 门店/套餐都从后端取,写死会和库里数据对不上,放号直接失败
  const [storeRes, pkgRes] = await Promise.all([
    crud.list('store', { page: 1, size: 100 }),
    crud.list('package', { page: 1, size: 200 }),
  ])
  stores.value = storeRes.list || []
  packages.value = pkgRes.list || []
  if (!dlg.storeName && stores.value.length) dlg.storeName = stores.value[0].name
  if (!dlg.packageName && packages.value.length) dlg.packageName = packages.value[0].name
})
</script>

<style scoped>
.stock-bar { display: flex; align-items: center; gap: 10px; }
</style>
