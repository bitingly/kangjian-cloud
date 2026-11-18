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

/** 真实后端从接口取;这里先用固定结构展示 15 问里"报告为什么异步生成"的落点 */
const items = ref([
  { name: '身高体重', result: '175cm / 68kg', abnormal: false, suggestion: '体重正常' },
  { name: '血压', result: '126/82 mmHg', abnormal: false, suggestion: '正常范围' },
  { name: '血常规', result: '白细胞 6.8 ×10⁹/L', abnormal: false, suggestion: '正常' },
  { name: '肝功能', result: 'ALT 52 U/L(参考 0-40)', abnormal: true, suggestion: '轻度升高,建议复查并戒酒' },
  { name: '心电图', result: '窦性心律', abnormal: false, suggestion: '正常' },
  { name: '胸部正位片', result: '未见明显异常', abnormal: false, suggestion: '正常' },
])

function onDownload() {
  ElMessage.success(`开始下载:${report.value.fileName}`)
  window.open(`/api/c/reports/${route.params.id}/download`, '_blank')
}

onMounted(async () => {
  loading.value = true
  try {
    report.value = await getReport(route.params.id)
  } finally {
    loading.value = false
  }
})
</script>
