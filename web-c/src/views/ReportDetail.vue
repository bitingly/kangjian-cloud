<template>
  <div v-loading="loading" class="kj-container">
    <el-page-header content="体检报告" @back="$router.back()" style="margin-bottom: 18px" />

    <template v-if="report">
      <!-- 基本信息:只展示报告归属,报告内容一律以 PDF 原件为准 -->
      <div class="kj-card kj-mb">
        <div class="kj-card-head">
          <span>{{ report.packageName }} · {{ report.customerName }}</span>
          <el-tag :type="statusType(report.status)" effect="light">{{ report.status }}</el-tag>
        </div>
        <div class="kj-card-body">
          <el-descriptions :column="2" border>
            <el-descriptions-item label="体检人">{{ report.customerName }}</el-descriptions-item>
            <el-descriptions-item label="体检日期">{{ report.examDate }}</el-descriptions-item>
          </el-descriptions>
        </div>
      </div>

      <!-- 报告文件:管理端上传的体检机构 PDF 原件,下载按钮放在这里 -->
      <div class="kj-card">
        <div class="kj-card-head"><span>报告文件</span></div>
        <div class="kj-card-body">
          <div class="file-row">
            <div class="file-meta">
              <div class="file-name">
                <span v-if="report.fileName" class="kj-mono">{{ report.fileName }}</span>
                <span v-else class="kj-muted">尚未上传</span>
              </div>
              <p class="kj-muted file-tip">体检机构出具的 PDF 原件,报告内容以该文件为准。</p>
            </div>
            <el-button type="primary" :disabled="!report.fileName" @click="onDownload">
              下载报告(PDF)
            </el-button>
          </div>
          <p v-if="!report.fileName" class="kj-muted file-tip">
            报告尚未上传,请联系体检机构;上传后这里会变成「下载报告(PDF)」。
          </p>
        </div>
      </div>
    </template>
    <!-- 加载失败时 request.js 已弹红字,这里给个空态,不要留白屏 -->
    <el-empty v-else-if="!loading" description="报告不存在或加载失败" class="kj-empty" />
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import { getReport, downloadReport } from '@/api/report'
import { saveResponseAsFile } from '@/utils/download'
import { statusType } from '@/utils/format'

const route = useRoute()

const loading = ref(false)
const report = ref(null)

/** 下载体检机构出具的 PDF 原件(带 token 取二进制;window.open 不会带 Authorization) */
async function onDownload() {
  const fileName = report.value?.fileName
  if (!fileName) {
    ElMessage.warning('报告尚未上传,请联系体检机构')
    return
  }
  try {
    const blob = await downloadReport(route.params.id)
    const res = await saveResponseAsFile(blob, fileName)
    if (!res.ok) {
      ElMessage.error(res.msg)
      return
    }
    ElMessage.success(`开始下载:${fileName}`)
  } catch (e) {
    /* 网络 / 登录问题已由 request.js 统一提示 */
  }
}

onMounted(async () => {
  loading.value = true
  try {
    const res = await getReport(route.params.id)
    // request.js 约定:业务失败返回 [],不能当成"一份空报告"渲染
    report.value = Array.isArray(res) ? null : res
  } finally {
    loading.value = false
  }
})
</script>

<style scoped>
.file-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 18px;
  flex-wrap: wrap;
}
.file-meta {
  min-width: 0;
}
.file-name {
  font-size: 15px;
  font-weight: 500;
  word-break: break-all;
}
.file-tip {
  margin: 8px 0 0;
  font-size: 12px;
  line-height: 1.7;
}
</style>
