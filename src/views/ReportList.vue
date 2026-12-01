<template>
  <div class="kj-container">
    <h1 class="kj-page-title">我的报告</h1>
    <p class="kj-page-sub">体检完成后由医生审核,报告异步生成,可在线查看与下载</p>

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
        <el-table-column label="操作" width="200">
          <template #default="{ row }">
            <el-button text type="primary" size="small" @click="$router.push(`/reports/${row.id}`)">查看报告</el-button>
            <el-button
              text
              type="primary"
              size="small"
              :disabled="row.status !== '已生成'"
              @click="onDownload(row)"
            >下载报告(.txt)</el-button>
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
import { listReports } from '@/api/report'
import { statusType } from '@/utils/format'

const loading = ref(false)
const list = ref([])

function onDownload(row) {
  // 后端:GET /api/c/reports/{id}/download 返回 UTF-8 纯文本(.txt)报告 —— 演示版导出
  // ★ 文案必须和后端一致:不是 PDF,也不是 docx(P1-9)
  ElMessage.success(`开始下载:${row.fileName}`)
  window.open(`/api/c/reports/${row.id}/download`, '_blank')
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
