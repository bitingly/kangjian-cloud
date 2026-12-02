<template>
  <div class="kj-container">
    <h1 class="kj-page-title">报告中心</h1>
    <p class="kj-page-sub">报告由 POI 模板异步生成,失败可重试;对应 app_report / app_report_item 表</p>

    <div class="kj-card">
      <div class="kj-filter">
        <el-select v-model="q.status" placeholder="生成状态" clearable style="width: 150px" @change="load">
          <el-option v-for="s in ['生成中', '已生成', '生成失败']" :key="s" :label="s" :value="s" />
        </el-select>
        <el-input v-model="q.keyword" placeholder="客户 / 报告编号" clearable style="width: 220px" @keyup.enter="load" @clear="load" />
        <el-button type="primary" @click="load">查询</el-button>
        <el-button @click="reset">重置</el-button>
      </div>

      <el-table v-loading="loading" :data="rows">
        <el-table-column prop="reportNo" label="报告编号" width="160">
          <template #default="{ row }"><span class="kj-mono">{{ row.reportNo }}</span></template>
        </el-table-column>
        <el-table-column prop="customerName" label="客户" width="110" />
        <el-table-column prop="packageName" label="套餐" min-width="180" />
        <el-table-column prop="examDate" label="体检日期" width="130" />
        <el-table-column label="异常项" width="100">
          <template #default="{ row }">
            <el-tag :type="row.abnormalCount > 0 ? 'danger' : 'success'" effect="light" size="small">
              {{ row.abnormalCount }} 项
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="110">
          <template #default="{ row }">
            <el-tag :type="statusType(row.status)" effect="light">{{ row.status }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="retryCount" label="重试次数" width="100" />
        <el-table-column label="操作" width="190" fixed="right">
          <template #default="{ row }">
            <el-button
              v-if="row.status === '生成失败'"
              text type="warning" size="small"
              @click="onRetry(row)"
            >重新生成</el-button>
            <el-button
              text type="primary" size="small"
              :disabled="row.status !== '已生成'"
              @click="onDownload(row)"
            >下载 docx</el-button>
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
import { retryReport } from '@/api/admin'
import { statusType } from '@/utils/format'

const loading = ref(false)
const rows = ref([])
const total = ref(0)
const q = reactive({ page: 1, size: 10, keyword: '', status: '' })

async function load() {
  loading.value = true
  try {
    const res = await crud.list('report', { ...q })
    rows.value = res.list || []
    total.value = res.total || 0
  } finally {
    loading.value = false
  }
}

function reset() {
  Object.assign(q, { page: 1, keyword: '', status: '' })
  load()
}

async function onRetry(row) {
  await retryReport(row.id)
  ElMessage.success('已提交重新生成')
  load()
}

function onDownload(row) {
  ElMessage.success('开始下载:' + row.fileName)
  window.open(`/api/admin/report/${row.id}/download`, '_blank')
}

onMounted(load)
</script>
