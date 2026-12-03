<template>
  <div class="kj-container">
    <h1 class="kj-page-title">报告上传</h1>
    <p class="kj-page-sub">
      上传体检机构出具的 PDF 报告原件。上传成功后,C 端用户即可在「我的报告」里下载这份原件
    </p>

    <div class="kj-card">
      <!-- 筛选条:报告号 / 体检人关键字 + 状态 -->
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
        <el-select v-model="q.status" placeholder="状态" clearable style="width: 130px" @change="reload">
          <el-option label="待上传" value="待上传" />
          <el-option label="已上传" value="已上传" />
        </el-select>
        <el-button type="primary" @click="reload">查询</el-button>
        <el-button @click="reset">重置</el-button>
      </div>

      <el-table v-loading="loading" :data="rows">
        <el-table-column prop="reportNo" label="报告号" min-width="150" />
        <el-table-column prop="customerName" label="体检人" width="100" />
        <el-table-column prop="packageName" label="套餐" min-width="180" show-overflow-tooltip />
        <el-table-column prop="examDate" label="体检日期" width="120" />
        <el-table-column label="状态" width="100">
          <template #default="{ row }">
            <el-tag :type="statusType(row.status)" effect="light" size="small">{{ row.status }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="文件名" min-width="220" show-overflow-tooltip>
          <template #default="{ row }">
            <span v-if="row.fileName" class="kj-mono">{{ row.fileName }}</span>
            <span v-else class="kj-muted">未上传</span>
          </template>
        </el-table-column>
        <el-table-column label="大小" width="100">
          <template #default="{ row }">{{ fileSizeText(row.fileSize) }}</template>
        </el-table-column>
        <el-table-column prop="uploadedTime" label="上传时间" width="170">
          <template #default="{ row }">{{ row.uploadedTime || '—' }}</template>
        </el-table-column>
        <el-table-column prop="uploadedBy" label="上传人" width="110">
          <template #default="{ row }">{{ row.uploadedBy || '—' }}</template>
        </el-table-column>
        <el-table-column label="操作" width="130" fixed="right">
          <template #default="{ row }">
            <el-button text type="primary" size="small" @click="openPick(row)">
              {{ row.fileName ? '重新上传' : '上传 PDF' }}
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

    <!--
      隐藏的 file input:表格里每一行都有「上传」按钮,共用一个选择器最简单,
      也避免 el-upload 在 v-for 里要按行拿 ref 才能 clearFiles(同一个文件选第二次不触发 change)
    -->
    <input
      ref="fileInput"
      type="file"
      accept=".pdf,application/pdf"
      class="hidden-input"
      @change="onFileChange"
    />

    <!-- 选完文件先确认再传,避免点错行直接覆盖掉已上传的报告 -->
    <el-dialog v-model="dlg.visible" title="上传报告 PDF" width="520px">
      <el-descriptions v-if="dlg.row" :column="1" border size="small">
        <el-descriptions-item label="报告号">
          <span class="kj-mono">{{ dlg.row.reportNo }}</span>
        </el-descriptions-item>
        <el-descriptions-item label="体检人">{{ dlg.row.customerName || '—' }}</el-descriptions-item>
        <el-descriptions-item label="套餐">{{ dlg.row.packageName || '—' }}</el-descriptions-item>
        <el-descriptions-item label="已上传文件">
          <span v-if="dlg.row.fileName" class="kj-mono">{{ dlg.row.fileName }}</span>
          <span v-else class="kj-muted">—</span>
        </el-descriptions-item>
        <el-descriptions-item label="本次选择">
          <span class="kj-mono">{{ dlg.file?.name }}</span>
          <span class="kj-muted">({{ fileSizeText(dlg.file?.size) }})</span>
        </el-descriptions-item>
      </el-descriptions>
      <el-alert
        v-if="dlg.row?.fileName"
        type="warning"
        :closable="false"
        show-icon
        style="margin-top: 12px"
        title="这份报告已经有文件了,继续上传会覆盖旧文件"
      />
      <template #footer>
        <el-button @click="dlg.visible = false">取消</el-button>
        <el-button type="primary" :loading="dlg.uploading" @click="confirmUpload">开始上传</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { Search } from '@element-plus/icons-vue'
import { listReports, uploadReportFile } from '@/api/report'
import { statusType } from '@/utils/format'

/** 和后端 kj.report.max-size-mb 保持一致:前端先拦一次,省一次无效请求 */
const MAX_MB = 20

const loading = ref(false)
const rows = ref([])
const total = ref(0)
const q = reactive({ page: 1, size: 10, keyword: '', status: '' })

const fileInput = ref(null)
const dlg = reactive({ visible: false, row: null, file: null, uploading: false })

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

/** 选中某一行 → 打开系统文件选择器 */
function openPick(row) {
  dlg.row = row
  dlg.file = null
  if (fileInput.value) fileInput.value.value = ''
  fileInput.value?.click()
}

function onFileChange(e) {
  const file = e.target.files?.[0]
  if (!file) return
  if (!/\.pdf$/i.test(file.name)) {
    ElMessage.error('只支持上传 PDF 文件')
    return
  }
  // 有的浏览器给空 type(直接拖文件),这时以扩展名为准,后端还会再校验一次
  if (file.type && file.type !== 'application/pdf') {
    ElMessage.error('只支持上传 PDF 文件')
    return
  }
  if (file.size > MAX_MB * 1024 * 1024) {
    ElMessage.error(`文件不能超过 ${MAX_MB}MB`)
    return
  }
  dlg.file = file
  dlg.visible = true
}

async function confirmUpload() {
  if (!dlg.row || !dlg.file) return
  dlg.uploading = true
  try {
    await uploadReportFile(dlg.row.id, dlg.file)
    ElMessage.success('上传成功,用户端已可下载')
    dlg.visible = false
    dlg.file = null
    load()
  } finally {
    dlg.uploading = false
  }
}

function fileSizeText(size) {
  if (!size) return '—'
  if (size < 1024 * 1024) return `${Math.max(1, Math.round(size / 1024))} KB`
  return `${(size / 1024 / 1024).toFixed(2)} MB`
}

onMounted(load)
</script>

<style scoped>
.hidden-input {
  display: none;
}
</style>
