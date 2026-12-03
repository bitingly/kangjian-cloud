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
              <span v-if="report.fileName" class="kj-mono">{{ report.fileName }}</span>
              <span v-else class="kj-muted">尚未上传</span>
            </el-descriptions-item>
            <el-descriptions-item label="文件说明">体检机构出具的 PDF 原件</el-descriptions-item>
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

      <!-- 总检结论:只做「检查项异常标记的统计」,前端不写任何医学判断 -->
      <div class="kj-card">
        <div class="kj-card-head"><span>总检结论</span></div>
        <div class="kj-card-body">
          <template v-if="items.length">
            <el-alert
              :type="abnormalItems.length ? 'warning' : 'success'"
              :closable="false"
              show-icon
              :title="
                abnormalItems.length
                  ? `本次体检共 ${items.length} 项检查,其中 ${abnormalItems.length} 项标记为异常`
                  : `本次体检共 ${items.length} 项检查,均未标记异常`
              "
            />
            <ul v-if="abnormalItems.length" class="abnormal-list">
              <li v-for="it in abnormalItems" :key="it.name">
                <span class="kj-mono">{{ it.name }}</span>:{{ it.result }}
                <span v-if="it.suggestion" class="kj-muted">({{ it.suggestion }})</span>
              </li>
            </ul>
            <p class="kj-muted disclaimer">
              以上为系统按检查项的「异常」标记自动汇总,不构成诊断结论;最终结论以体检机构出具的正式报告为准。
            </p>
          </template>
          <p v-else class="kj-muted disclaimer">
            本报告暂未返回检查项明细,无法汇总结论,请以报告原件为准。
          </p>
          <el-button type="primary" style="margin-top: 16px" :disabled="!report.fileName" @click="onDownload">
            下载报告(PDF)
          </el-button>
          <p v-if="!report.fileName" class="kj-muted disclaimer">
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
import { ref, computed, onMounted } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import { getReport, downloadReport } from '@/api/report'
import { saveResponseAsFile } from '@/utils/download'
import { statusType } from '@/utils/format'

const route = useRoute()

const loading = ref(false)
const report = ref(null)

// 检查项来自后端:GET /c/reports/{id} 返回的 items
const items = ref([])

/** 异常项(后端 ReportItemVO.abnormal) —— "总检结论"只由它统计出来,不再写死 */
const abnormalItems = computed(() => items.value.filter((i) => Boolean(i.abnormal)))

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
    items.value = report.value?.items || []
  } finally {
    loading.value = false
  }
})
</script>

<style scoped>
.abnormal-list {
  margin: 14px 0 0;
  padding-left: 20px;
  font-size: 14px;
  line-height: 1.9;
}
.abnormal-list li::marker {
  color: var(--el-color-danger);
}
.disclaimer {
  margin: 14px 0 0;
  font-size: 12px;
  line-height: 1.7;
}
</style>
