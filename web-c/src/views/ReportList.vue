<template>
  <div class="kj-container">
    <h1 class="kj-page-title">我的报告</h1>
    <p class="kj-page-sub">体检完成后医生逐项录入结果,审核出报告即可在这里查看,也可导出 Excel 留档</p>

    <div v-loading="loading" class="kj-card">
      <el-table v-if="list.length" :data="list">
        <el-table-column prop="packageName" label="体检套餐" min-width="200" />
        <el-table-column prop="customerName" label="体检人" width="110" />
        <el-table-column prop="examDate" label="体检日期" width="130" />
        <el-table-column label="状态" width="110">
          <template #default="{ row }">
            <el-tag :type="statusType(row.status)" effect="light">{{ row.status }}</el-tag>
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
        <el-table-column label="操作" width="220">
          <template #default="{ row }">
            <el-button text type="primary" size="small" @click="$router.push(`/reports/${row.id}`)">
              查看报告
            </el-button>
            <el-button
              text
              type="primary"
              size="small"
              :disabled="row.status !== '已审核'"
              :title="row.status === '已审核' ? '' : '报告审核后才能导出'"
              @click="onExport(row)"
            >
              导出 Excel
            </el-button>
          </template>
        </el-table-column>
      </el-table>
      <el-empty v-else description="还没有报告" class="kj-empty" />
    </div>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { listReports, exportReportExcel } from '@/api/report'
import { saveResponseAsFile } from '@/utils/download'
import { statusType } from '@/utils/format'

const loading = ref(false)
const list = ref([])

/** 导出结构化 xlsx:后端只放行已审核的报告,失败时会把 JSON 错误包成 Blob */
async function onExport(row) {
  try {
    const blob = await exportReportExcel(row.id)
    const res = await saveResponseAsFile(blob, `${row.reportNo || 'report'}-体检报告.xlsx`)
    if (!res.ok) {
      ElMessage.error(res.msg)
      return
    }
    ElMessage.success('开始下载结构化报告')
  } catch (e) {
    /* 网络 / 登录问题已由 request.js 统一提示 */
  }
}

onMounted(async () => {
  loading.value = true
  try {
    const res = await listReports()
    list.value = Array.isArray(res) ? res : (res?.list || [])
  } finally {
    loading.value = false
  }
})
</script>

<style scoped>
.abnormal-count {
  color: var(--el-color-danger);
  font-weight: 600;
}
</style>
