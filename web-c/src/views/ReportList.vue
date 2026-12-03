<template>
  <div class="kj-container">
    <h1 class="kj-page-title">我的报告</h1>
    <p class="kj-page-sub">报告由体检机构出具,管理端上传 PDF 原件后即可下载</p>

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
        <el-table-column label="报告文件" min-width="180" show-overflow-tooltip>
          <template #default="{ row }">
            <span v-if="row.fileName" class="kj-mono">{{ row.fileName }}</span>
            <span v-else class="kj-muted">尚未上传</span>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="220">
          <template #default="{ row }">
            <el-button text type="primary" size="small" @click="$router.push(`/reports/${row.id}`)">查看报告</el-button>
            <el-button
              text
              type="primary"
              size="small"
              :disabled="!row.fileName"
              :title="row.fileName ? '' : '报告尚未上传,请联系体检机构'"
              @click="onDownload(row)"
            >下载报告(PDF)</el-button>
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
import { listReports, downloadReport } from '@/api/report'
import { saveResponseAsFile } from '@/utils/download'
import { statusType } from '@/utils/format'

const loading = ref(false)
const list = ref([])

/** 下载体检机构出具的 PDF 原件(带 token 取二进制,不能 window.open) */
async function onDownload(row) {
  if (!row.fileName) {
    ElMessage.warning('报告尚未上传,请联系体检机构')
    return
  }
  try {
    const blob = await downloadReport(row.id)
    const res = await saveResponseAsFile(blob, row.fileName)
    if (!res.ok) {
      ElMessage.error(res.msg)
      return
    }
    ElMessage.success(`开始下载:${row.fileName}`)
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
