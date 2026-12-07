<template>
  <div v-loading="loading" class="kj-container">
    <el-page-header content="体检报告" @back="$router.back()" style="margin-bottom: 18px" />

    <template v-if="report">
      <!-- 基本信息 -->
      <div class="kj-card kj-mb">
        <div class="kj-card-head">
          <span>{{ report.packageName }} · {{ report.customerName }}</span>
          <el-tag :type="statusType(report.status)" effect="light">{{ report.status }}</el-tag>
        </div>
        <div class="kj-card-body">
          <el-descriptions :column="2" border>
            <el-descriptions-item label="报告号">
              <span class="kj-mono">{{ report.reportNo }}</span>
            </el-descriptions-item>
            <el-descriptions-item label="体检日期">{{ report.examDate || '—' }}</el-descriptions-item>
            <el-descriptions-item label="体检人">{{ report.customerName }}</el-descriptions-item>
            <el-descriptions-item label="主检医生">{{ report.examDoctor || '—' }}</el-descriptions-item>
          </el-descriptions>

          <el-alert
            v-if="report.audited && report.abnormalCount > 0"
            type="warning"
            :closable="false"
            show-icon
            style="margin-top: 12px"
            :title="`本次体检共有 ${report.abnormalCount} 项结果偏离参考范围,请查看下方明细并遵医嘱复查`"
          />
        </div>
      </div>

      <!-- 结构化结果:按检查组分组。只有审核出报告后后端才返回 items -->
      <div v-if="groups.length" class="kj-card kj-mb">
        <div class="kj-card-head">
          <span>检查结果</span>
          <el-button type="primary" plain size="small" @click="onExport">下载结构化报告(Excel)</el-button>
        </div>
        <div class="kj-card-body">
          <div v-for="g in groups" :key="g.name" class="group-block">
            <div class="group-title">{{ g.name }}</div>
            <el-table :data="g.items" size="small" :row-class-name="rowClass">
              <el-table-column prop="name" label="检查项目" min-width="150" />
              <el-table-column prop="result" label="结果" width="120" />
              <el-table-column label="单位" width="100">
                <template #default="{ row }">{{ row.unit || '—' }}</template>
              </el-table-column>
              <el-table-column label="参考范围" width="140">
                <template #default="{ row }">{{ row.refRange || '—' }}</template>
              </el-table-column>
              <el-table-column label="提示" width="90" align="center">
                <template #default="{ row }">
                  <el-tag v-if="row.abnormalText" type="danger" effect="light" size="small">
                    {{ row.abnormalText }}
                  </el-tag>
                  <span v-else class="kj-muted">正常</span>
                </template>
              </el-table-column>
              <el-table-column prop="suggestion" label="医生建议" min-width="180">
                <template #default="{ row }">{{ row.suggestion || '—' }}</template>
              </el-table-column>
            </el-table>
          </div>
        </div>
      </div>

      <!-- 结论 -->
      <div v-if="report.audited" class="kj-card kj-mb">
        <div class="kj-card-head"><span>总检结论</span></div>
        <div class="kj-card-body">
          <p class="conclusion">{{ report.conclusion || '未见明显异常' }}</p>
          <template v-if="report.advice">
            <div class="advice-title">健康建议</div>
            <p class="conclusion">{{ report.advice }}</p>
          </template>
        </div>
      </div>

      <!-- 未审核:结果是草稿,后端不返回明细。给一个明确的状态,不要留空白 -->
      <div v-if="!report.audited" class="kj-card">
        <div class="kj-card-head"><span>检查结果</span></div>
        <div class="kj-card-body">
          <el-empty :description="`报告${report.status || '生成中'},医生审核后即可查看明细并导出`" />
        </div>
      </div>
    </template>
    <!-- 加载失败时 request.js 已弹红字,这里给个空态,不要留白屏 -->
    <el-empty v-else-if="!loading" description="报告不存在或加载失败" class="kj-empty" />
  </div>
</template>

<script setup>
import { computed, ref, onMounted } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import { getReport, exportReportExcel } from '@/api/report'
import { saveResponseAsFile } from '@/utils/download'
import { statusType } from '@/utils/format'

const route = useRoute()

const loading = ref(false)
const report = ref(null)

/**
 * 明细是按检查组平铺返回的,这里按 groupName 归组。
 * 用 reduce + 保持出现顺序:后端已经按 sort 排好了,前端只做分组不做排序,
 * 免得两处排序规则不一致。
 */
const groups = computed(() => {
  const items = report.value?.items || []
  const map = new Map()
  for (const item of items) {
    const name = item.groupName || '其他'
    if (!map.has(name)) map.set(name, [])
    map.get(name).push(item)
  }
  return [...map.entries()].map(([name, list]) => ({ name, items: list }))
})

function rowClass({ row }) {
  return row.abnormal ? 'abnormal-row' : ''
}

/** 下载结构化 xlsx(报告只有这一种可下载形态) */
async function onExport() {
  try {
    const blob = await exportReportExcel(route.params.id)
    const name = `${report.value?.reportNo || 'report'}-体检报告.xlsx`
    const res = await saveResponseAsFile(blob, name)
    if (!res.ok) {
      ElMessage.error(res.msg)
      return
    }
    ElMessage.success('开始下载结构化报告')
  } catch (e) {
    /* 同上 */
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
.group-block + .group-block {
  margin-top: 18px;
}
.group-title {
  font-size: 14px;
  font-weight: 600;
  margin-bottom: 8px;
}
.conclusion {
  margin: 0;
  line-height: 1.9;
  white-space: pre-wrap;
}
.advice-title {
  margin: 16px 0 6px;
  font-size: 14px;
  font-weight: 600;
}
:deep(.abnormal-row) {
  background: var(--el-color-danger-light-9);
}
</style>
