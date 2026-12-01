<template>
  <div v-loading="loading" class="kj-container">
    <el-page-header content="体检报告" @back="$router.back()" style="margin-bottom: 18px" />

    <template v-if="report">
      <div class="kj-card kj-mb">
        <div class="kj-card-head">
          <span>{{ report.packageName }} · {{ report.customerName }}</span>
          <el-tag :type="statusType(report.status)" effect="light">{{ report.status }}</el-tag>
        </div>
        <div class="kj-card-body">
          <el-descriptions :column="2" border>
            <el-descriptions-item label="体检人">{{ report.customerName }}</el-descriptions-item>
            <el-descriptions-item label="体检日期">{{ report.examDate }}</el-descriptions-item>
            <el-descriptions-item label="报告文件">
              <span class="kj-mono">{{ report.fileName }}</span>
            </el-descriptions-item>
            <el-descriptions-item label="生成方式">异步生成(POI 模板导出 docx)</el-descriptions-item>
          </el-descriptions>
        </div>
      </div>

      <div class="kj-card kj-mb">
        <div class="kj-card-head"><span>检查结果</span></div>
        <el-table :data="items" size="small">
          <el-table-column prop="name" label="检查项" min-width="180" />
          <el-table-column prop="result" label="结果" min-width="160" />
          <el-table-column label="结论" width="100">
            <template #default="{ row }">
              <el-tag v-if="row.abnormal" type="danger" effect="light" size="small">异常</el-tag>
              <el-tag v-else type="success" effect="light" size="small">正常</el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="suggestion" label="建议" min-width="200" />
        </el-table>
      </div>

      <div class="kj-card">
        <div class="kj-card-head"><span>总检结论</span></div>
        <div class="kj-card-body">
          <el-alert
            type="warning"
            :closable="false"
            show-icon
            title="本次体检发现 1 项异常"
            description="肝功能 ALT 52 U/L,略高于参考值(0-40)。建议近期复查肝功能,避免饮酒和熬夜。"
          />
          <el-button type="primary" style="margin-top: 16px" @click="onDownload">
            下载 docx 报告
          </el-button>
        </div>
      </div>
    </template>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import { getReport } from '@/api/report'
import { statusType } from '@/utils/format'

const route = useRoute()

const loading = ref(false)
const report = ref(null)

// ★ 检查项来自后端:GET /c/reports/{id} 返回的 items
const items = ref([])

function onDownload() {
  ElMessage.success(`开始下载:${report.value.fileName}`)
  window.open(`/api/c/reports/${route.params.id}/download`, '_blank')
}

onMounted(async () => {
  loading.value = true
  try {
    const res = await getReport(route.params.id)
    report.value = res
    items.value = res?.items || []
  } finally {
    loading.value = false
  }
})
</script>
