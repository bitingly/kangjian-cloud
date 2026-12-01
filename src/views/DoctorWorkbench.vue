<template>
  <div v-loading="loading" class="kj-container">
    <h1 class="kj-page-title">医生工作站</h1>
    <p class="kj-page-sub">按检查组录入检查结果,标记异常项,提交后触发报告异步生成</p>

    <template v-if="exam">
      <!-- 客户信息 -->
      <div class="kj-card kj-mb">
        <div class="kj-card-body patient-bar">
          <div class="patient-main">
            <el-avatar :size="44" style="background: var(--el-color-primary)">
              {{ exam.customerName?.charAt(0) }}
            </el-avatar>
            <div>
              <div class="patient-name">
                {{ exam.customerName }}
                <el-tag size="small" effect="plain" style="margin-left: 8px">{{ genderText(exam.gender) }} · {{ exam.age }} 岁</el-tag>
              </div>
              <div class="kj-muted">
                {{ exam.packageName }} · {{ exam.examineeType }}体检 ·
                <span class="kj-mono">{{ exam.orderNo }}</span>
              </div>
            </div>
          </div>
          <div class="patient-stat">
            <div>
              <div class="kj-muted" style="font-size: 12.5px">异常项</div>
              <div class="stat-num danger">{{ abnormalCount }}</div>
            </div>
            <div>
              <div class="kj-muted" style="font-size: 12.5px">已录入</div>
              <div class="stat-num">{{ filledCount }} / {{ totalCount }}</div>
            </div>
          </div>
        </div>
      </div>

      <!-- 按检查组录入 -->
      <div class="kj-card kj-mb">
        <div class="kj-card-head"><span>检查结果录入</span></div>
        <div class="kj-card-body">
          <el-collapse v-model="activeGroups">
            <el-collapse-item v-for="g in exam.groups" :key="g.name" :name="g.name">
              <template #title>
                <span class="group-title">{{ g.name }}</span>
                <el-tag size="small" effect="plain" style="margin-left: 8px">{{ g.items.length }} 项</el-tag>
                <el-tag v-if="g.items.some(i => i.abnormal)" size="small" type="danger" effect="light" style="margin-left: 6px">
                  含异常
                </el-tag>
              </template>

              <el-table :data="g.items" size="small" border>
                <el-table-column prop="name" label="检查项" min-width="200">
                  <template #default="{ row }">
                    {{ row.name }}
                    <span class="kj-muted kj-mono" style="font-size: 11.5px"> {{ row.code }}</span>
                  </template>
                </el-table-column>
                <el-table-column prop="unit" label="单位" width="110" />
                <el-table-column prop="ref" label="参考范围" min-width="150" />
                <el-table-column label="结果" min-width="200">
                  <template #default="{ row }">
                    <el-input v-model="row.value" size="small" placeholder="录入结果" />
                  </template>
                </el-table-column>
                <el-table-column label="异常" width="100">
                  <template #default="{ row }">
                    <el-switch v-model="row.abnormal" active-text="" />
                  </template>
                </el-table-column>
              </el-table>
            </el-collapse-item>
          </el-collapse>
        </div>
      </div>

      <!-- 总检结论 -->
      <div class="kj-card">
        <div class="kj-card-head"><span>总检结论与建议</span></div>
        <div class="kj-card-body">
          <el-form label-width="90px">
            <el-form-item label="总检结论">
              <el-input v-model="exam.conclusion" type="textarea" :rows="3" placeholder="如:本次体检发现 1 项异常" />
            </el-form-item>
            <el-form-item label="健康建议">
              <el-input v-model="exam.suggestion" type="textarea" :rows="3" placeholder="如:肝功能轻度升高,建议复查并戒酒..." />
            </el-form-item>
            <el-form-item>
              <el-button type="primary" :loading="submitting" :disabled="!canSubmit" @click="onSubmit">
                提交审核并生成报告
              </el-button>
              <el-button @click="onSaveDraft">保存草稿</el-button>
              <span v-if="!canSubmit" class="kj-muted" style="margin-left: 10px; font-size: 12.5px">
                还有 {{ totalCount - filledCount }} 项未录入,不能提交
              </span>
            </el-form-item>
          </el-form>
        </div>
      </div>
    </template>
  </div>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { getExam, saveExam } from '@/api/admin'
import { genderText } from '@/utils/format'

const loading = ref(false)
const submitting = ref(false)
const exam = ref(null)
const activeGroups = ref([])

const allItems = computed(() => exam.value?.groups.flatMap((g) => g.items) || [])
const abnormalCount = computed(() => allItems.value.filter((i) => i.abnormal).length)
const totalCount = computed(() => allItems.value.length)
const filledCount = computed(() => allItems.value.filter((i) => i.value && String(i.value).trim()).length)
const canSubmit = computed(() => filledCount.value === totalCount.value && totalCount.value > 0)

async function onSaveDraft() {
  submitting.value = true
  try {
    await saveExam({ groups: exam.value.groups, conclusion: exam.value.conclusion, suggestion: exam.value.suggestion })
    ElMessage.success('草稿已保存')
  } finally {
    submitting.value = false
  }
}

async function onSubmit() {
  submitting.value = true
  try {
    await saveExam({ groups: exam.value.groups, conclusion: exam.value.conclusion, suggestion: exam.value.suggestion })
    ElMessage.success('已提交审核,报告将异步生成')
  } finally {
    submitting.value = false
  }
}

onMounted(async () => {
  loading.value = true
  try {
    exam.value = await getExam()
    activeGroups.value = (exam.value.groups || []).map((g) => g.name)
  } finally {
    loading.value = false
  }
})
</script>

<style scoped>
.patient-bar { display: flex; align-items: center; justify-content: space-between; gap: 20px; flex-wrap: wrap; }
.patient-main { display: flex; align-items: center; gap: 14px; }
.patient-name { font-size: 17px; font-weight: 600; margin-bottom: 2px; }
.patient-stat { display: flex; gap: 30px; }
.stat-num { font-size: 22px; font-weight: 700; color: var(--el-color-primary); }
.stat-num.danger { color: #dc2626; }
.group-title { font-weight: 600; }
</style>
