<template>
  <div v-loading="loading" class="kj-container">
    <div class="head">
      <div>
        <h1 class="kj-page-title">体检结果录入</h1>
        <p class="kj-page-sub">
          按套餐配置逐项录入检查结果。异常标记由后端按参考范围计算 —— 只填结果值,
          系统会把超出范围的那一项自动标成偏高/偏低
        </p>
      </div>
      <div class="head-actions">
        <el-button @click="$router.back()">返回</el-button>
        <el-button :disabled="form.audited || saving" @click="onSave">保存</el-button>
        <el-button type="primary" :disabled="form.audited || !form.filledCount" @click="openAudit">
          审核出报告
        </el-button>
        <el-button type="success" plain :disabled="!form.audited" @click="onExport">导出 xlsx</el-button>
      </div>
    </div>

    <div class="kj-card">
      <el-descriptions :column="3" border size="small">
        <el-descriptions-item label="报告号">{{ form.reportNo }}</el-descriptions-item>
        <el-descriptions-item label="体检人">{{ form.memberName || '—' }}</el-descriptions-item>
        <el-descriptions-item label="体检日期">{{ form.examDate || '—' }}</el-descriptions-item>
        <el-descriptions-item label="套餐">{{ form.packageName || '—' }}</el-descriptions-item>
        <el-descriptions-item label="门店">{{ form.storeName || '—' }}</el-descriptions-item>
        <el-descriptions-item label="录入进度">
          <el-tag :type="statusTag" effect="light" size="small">{{ form.examStatusText }}</el-tag>
          <span class="progress-text">{{ form.filledCount }} / {{ form.totalCount }} 项</span>
          <span v-if="form.abnormalCount" class="abnormal-text">异常 {{ form.abnormalCount }} 项</span>
        </el-descriptions-item>
      </el-descriptions>

      <el-alert
        v-if="form.audited"
        type="success"
        :closable="false"
        show-icon
        style="margin-top: 12px"
        title="该报告已审核,内容已锁定"
        description="已出的报告是留档凭证,不能修改;如确需更正,请重新生成一份报告"
      />
    </div>

    <!-- 每个检查组一张卡片:医生按科室推进,一眼能看出还有哪组没做 -->
    <div v-for="g in form.groups" :key="g.groupName" class="kj-card group-card">
      <div class="group-head">
        <span class="group-name">{{ g.groupName }}</span>
        <span class="kj-muted">{{ g.filledCount }} / {{ g.itemCount }}</span>
      </div>

      <el-table :data="g.items" size="small" :row-class-name="rowClass">
        <el-table-column prop="itemName" label="检查项目" min-width="160" />
        <el-table-column prop="refRange" label="参考范围" width="150">
          <template #default="{ row }">{{ row.refRange || '—' }}</template>
        </el-table-column>
        <el-table-column prop="unit" label="单位" width="100">
          <template #default="{ row }">{{ row.unit || '—' }}</template>
        </el-table-column>
        <el-table-column label="结果" width="190">
          <template #default="{ row }">
            <el-input
              v-model="row.resultValue"
              size="small"
              :disabled="form.audited"
              :placeholder="resultTypeHint(row.resultType)"
            />
          </template>
        </el-table-column>
        <el-table-column label="提示" width="90" align="center">
          <template #default="{ row }">
            <el-tag v-if="row.abnormalText" type="danger" effect="light" size="small">
              {{ row.abnormalText }}
            </el-tag>
            <span v-else class="kj-muted">—</span>
          </template>
        </el-table-column>
        <el-table-column label="本项建议" min-width="200">
          <template #default="{ row }">
            <el-input
              v-model="row.doctorAdvice"
              size="small"
              :disabled="form.audited"
              placeholder="异常项建议复查方向"
            />
          </template>
        </el-table-column>
      </el-table>
    </div>

    <div v-if="!form.groups?.length" class="kj-card">
      <el-empty description="该套餐还没有配置检查项目,请先在「套餐管理」里给套餐加上检查组" />
    </div>

    <!-- 审核弹窗 -->
    <el-dialog v-model="auditVisible" title="审核出报告" width="560px">
      <el-form label-width="90px">
        <el-form-item label="总检结论">
          <el-input
            v-model="auditForm.conclusion"
            type="textarea"
            :rows="3"
            maxlength="1000"
            show-word-limit
            placeholder="例如:本次体检各项结果均在参考范围内,未见明显异常"
          />
        </el-form-item>
        <el-form-item label="健康建议">
          <el-input
            v-model="auditForm.advice"
            type="textarea"
            :rows="3"
            maxlength="1000"
            show-word-limit
            placeholder="例如:保持规律作息,建议 1 年后复查"
          />
        </el-form-item>
        <el-form-item label="主检医生">
          <el-input v-model="auditForm.examDoctor" maxlength="50" placeholder="医生姓名,会打印在报告上" />
        </el-form-item>
      </el-form>
      <el-alert
        type="warning"
        :closable="false"
        show-icon
        title="审核后录入内容将锁定,不能再次修改"
      />
      <template #footer>
        <el-button @click="auditVisible = false">取消</el-button>
        <el-button type="primary" :loading="auditing" @click="onAudit">确认审核</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import { auditReport, exportReport, getFill, saveFill } from '@/api/report'

const route = useRoute()
const reportId = route.params.id

const loading = ref(false)
const saving = ref(false)
const auditing = ref(false)
const auditVisible = ref(false)

/** 后端返回的整页数据(清单 + 进度 + 结论),表单直接在这上面改 */
const form = ref({ groups: [], filledCount: 0, totalCount: 0, abnormalCount: 0, audited: false })
const auditForm = reactive({ conclusion: '', advice: '', examDoctor: '' })

const statusTag = computed(() => {
  return { 0: 'info', 1: 'warning', 2: 'primary', 3: 'success' }[form.value.examStatus] || 'info'
})

/** 结果类型提示:阴阳性项填"阴性/阳性",文本项随便写 */
function resultTypeHint(type) {
  if (type === 2) return '阴性 / 阳性'
  if (type === 3) return '文字描述'
  if (type === 4) return '影像类,可留空'
  return '数值'
}

/** 异常行整行浅红底,医生扫一眼就能定位 */
function rowClass({ row }) {
  return row.abnormalText ? 'abnormal-row' : ''
}

async function load() {
  loading.value = true
  try {
    form.value = await getFill(reportId)
    auditForm.conclusion = form.value.conclusion || ''
    auditForm.advice = form.value.advice || ''
    auditForm.examDoctor = form.value.examDoctor || ''
  } finally {
    loading.value = false
  }
}

/**
 * 提交全部项(包括没填的)。
 * 定位键用 rowId(报告明细行主键)而不是 itemId —— 历史报告的 item_id 为空,
 * 按 itemId 提交会让这些报告一项都保存不上。
 */
function buildItems() {
  const items = []
  for (const g of form.value.groups || []) {
    for (const i of g.items) {
      items.push({
        rowId: i.rowId,
        resultValue: i.resultValue || null,
        doctorAdvice: i.doctorAdvice || null,
      })
    }
  }
  return items
}

async function onSave() {
  saving.value = true
  try {
    form.value = await saveFill(reportId, { items: buildItems() })
    ElMessage.success(`已保存,当前 ${form.value.filledCount} / ${form.value.totalCount} 项`)
  } finally {
    saving.value = false
  }
}

function openAudit() {
  if (!auditForm.conclusion && form.value.abnormalCount === 0) {
    auditForm.conclusion = '本次体检各项结果均在参考范围内,未见明显异常。'
  }
  auditVisible.value = true
}

async function onAudit() {
  auditing.value = true
  try {
    form.value = await auditReport(reportId, { ...auditForm })
    auditVisible.value = false
    ElMessage.success('已审核出报告,可以导出 xlsx 了')
  } finally {
    auditing.value = false
  }
}

async function onExport() {
  const blob = await exportReport(reportId)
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
  a.download = `${form.value.reportNo || 'report'}-体检报告.xlsx`
  a.style.display = 'none'
  document.body.appendChild(a)
  a.click()
  a.remove()
  setTimeout(() => URL.revokeObjectURL(url), 0)
}

onMounted(load)
</script>

<style scoped>
.head {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 16px;
}
.head-actions {
  display: flex;
  gap: 8px;
  flex-shrink: 0;
  padding-top: 8px;
}
.progress-text {
  margin-left: 8px;
  font-size: 13px;
}
.abnormal-text {
  margin-left: 10px;
  font-size: 13px;
  color: var(--el-color-danger);
  font-weight: 600;
}
.group-card {
  margin-top: 14px;
}
.group-head {
  display: flex;
  align-items: baseline;
  gap: 10px;
  margin-bottom: 10px;
}
.group-name {
  font-size: 15px;
  font-weight: 600;
}
:deep(.abnormal-row) {
  background: var(--el-color-danger-light-9);
}
</style>
