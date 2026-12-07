<template>
  <div class="kj-container">
    <h1 class="kj-page-title">报告管理</h1>
    <p class="kj-page-sub">
      体检完成后报告单会自动建出来,医生在这里进入录入页逐项填写结果、审核出报告;
      审核通过后即可导出 xlsx,客户端也能看到同一份结果
    </p>

    <div class="kj-card">
      <!-- 筛选条:报告号 / 体检人关键字 + 录入状态 -->
      <div class="kj-filter">
        <el-input
          v-model="q.keyword"
          placeholder="报告号 / 体检人"
          clearable
          style="width: 220px"
          :prefix-icon="Search"
          @keyup.enter="reload"
          @clear="reload"
        />
        <el-select v-model="q.status" placeholder="录入状态" clearable style="width: 140px" @change="reload">
          <el-option v-for="(label, code) in STATUS_TEXT" :key="code" :label="label" :value="label" />
        </el-select>
        <el-button type="primary" @click="reload">查询</el-button>
        <el-button @click="reset">重置</el-button>
      </div>

      <el-table v-loading="loading" :data="rows">
        <el-table-column prop="reportNo" label="报告号" min-width="160" />
        <el-table-column prop="customerName" label="体检人" width="100" />
        <el-table-column prop="packageName" label="套餐" min-width="180" show-overflow-tooltip />
        <el-table-column prop="examDate" label="体检日期" width="120" />
        <el-table-column label="录入状态" width="110">
          <template #default="{ row }">
            <el-tag :type="statusType(row.status)" effect="light" size="small">{{ row.status }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="异常项" width="90" align="center">
          <template #default="{ row }">
            <span v-if="row.status === '已审核' && row.abnormalCount > 0" class="abnormal-count">
              {{ row.abnormalCount }}
            </span>
            <span v-else class="kj-muted">—</span>
          </template>
        </el-table-column>
        <el-table-column prop="generatedTime" label="建单时间" width="170">
          <template #default="{ row }">{{ row.generatedTime || '—' }}</template>
        </el-table-column>
        <el-table-column label="操作" width="170" fixed="right">
          <template #default="{ row }">
            <!-- 录入是独立页面:一张报告几十个检查项,塞进弹窗没法用 -->
            <el-button text type="warning" size="small" @click="router.push(`/report/fill/${row.id}`)">
              {{ row.status === '已审核' ? '查看' : '录入' }}
            </el-button>
            <el-button
              text
              type="primary"
              size="small"
              :disabled="row.status !== '已审核'"
              :title="row.status === '已审核' ? '' : '审核后才能导出'"
              @click="onExport(row)"
            >
              导出
            </el-button>
          </template>
        </el-table-column>
      </el-table>

      <div class="kj-pager">
        <el-pagination
          v-model:current-page="q.page"
          v-model:page-size="q.size"
          :total="total"
          :page-sizes="[10, 20, 50]"
          layout="total, sizes, prev, pager, next"
          @change="load"
        />
      </div>
    </div>
  </div>
</template>

<script setup>
import { ref, reactive, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Search } from '@element-plus/icons-vue'
import { listReports, exportReport } from '@/api/report'
import { statusType } from '@/utils/format'

const router = useRouter()

/** 状态只有录入进度这一维:0 未开始 / 1 录入中 / 2 待审核 / 3 已审核(与后端一致) */
const STATUS_TEXT = {
  0: '未开始',
  1: '录入中',
  2: '待审核',
  3: '已审核',
}

const loading = ref(false)
const rows = ref([])
const total = ref(0)
const q = reactive({ page: 1, size: 10, keyword: '', status: '' })

async function load() {
  loading.value = true
  try {
    const res = await listReports({ ...q })
    rows.value = res.list || []
    total.value = res.total || 0
  } finally {
    loading.value = false
  }
}

/** 换条件要从第 1 页开始,否则可能出现"第 3 页没有数据" */
function reload() {
  q.page = 1
  load()
}

function reset() {
  q.keyword = ''
  q.status = ''
  reload()
}

async function onExport(row) {
  const blob = await exportReport(row.id)
  // 业务失败(未审核 / 无结果)后端返回 JSON,但 responseType=blob 会把它包成 Blob
  if (blob?.type?.includes('json')) {
    const text = await blob.text().catch(() => '')
    let msg = '导出失败'
    try {
      msg = JSON.parse(text).msg || msg
    } catch (e) {
      /* 保留兜底文案 */
    }
    ElMessage.error(msg)
    return
  }
  const url = URL.createObjectURL(blob)
  const a = document.createElement('a')
  a.href = url
  a.download = `${row.reportNo || 'report'}-体检报告.xlsx`
  a.style.display = 'none'
  document.body.appendChild(a)
  a.click()
  a.remove()
  setTimeout(() => URL.revokeObjectURL(url), 0)
}

onMounted(load)
</script>

<style scoped>
.abnormal-count {
  color: var(--el-color-danger);
  font-weight: 600;
}
</style>
