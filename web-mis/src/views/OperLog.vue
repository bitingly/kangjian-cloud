<template>
  <div class="kj-container">
    <h1 class="kj-page-title">操作日志</h1>
    <p class="kj-page-sub">
      管理端所有写操作的审计流水。请求参数已脱敏(密码、身份证、手机号只记 ***),
      失败的操作也会留痕 —— 反复尝试删数据的账号,恰恰是最该被看见的
    </p>

    <div class="kj-card">
      <div class="kj-filter">
        <el-input
          v-model="q.keyword"
          placeholder="模块 / 操作人 / 接口路径"
          clearable
          style="width: 240px"
          :prefix-icon="Search"
          @keyup.enter="reload"
          @clear="reload"
        />
        <el-select v-model="q.status" placeholder="结果" clearable style="width: 120px" @change="reload">
          <el-option label="成功" :value="1" />
          <el-option label="失败" :value="0" />
        </el-select>
        <el-button type="primary" @click="reload">查询</el-button>
        <el-button @click="reset">重置</el-button>
        <span class="kj-muted" style="margin-left: auto">共 {{ total }} 条</span>
      </div>

      <el-table v-loading="loading" :data="rows" stripe>
        <el-table-column prop="createTime" label="时间" width="170" />
        <el-table-column prop="title" label="模块" width="130" show-overflow-tooltip />
        <el-table-column label="类型" width="90">
          <template #default="{ row }">
            <el-tag :type="typeTag(row.businessType)" effect="light" size="small">
              {{ row.businessTypeText }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作人" width="120">
          <template #default="{ row }">
            <span v-if="row.operName">{{ row.operName }}</span>
            <span v-else class="kj-muted">—</span>
          </template>
        </el-table-column>
        <el-table-column label="接口" min-width="230" show-overflow-tooltip>
          <template #default="{ row }">
            <span class="kj-mono">{{ row.requestMethod }} {{ row.requestUri }}</span>
          </template>
        </el-table-column>
        <el-table-column label="耗时" width="90">
          <template #default="{ row }">
            <span :class="row.costMs > 500 ? 'slow' : ''">{{ row.costMs }} ms</span>
          </template>
        </el-table-column>
        <el-table-column label="结果" width="90">
          <template #default="{ row }">
            <el-tag :type="row.status === 1 ? 'success' : 'danger'" effect="light" size="small">
              {{ row.statusText }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="80" fixed="right">
          <template #default="{ row }">
            <el-button text type="primary" size="small" @click="open(row)">详情</el-button>
          </template>
        </el-table-column>
      </el-table>

      <div class="pager">
        <el-pagination
          v-model:current-page="q.page"
          v-model:page-size="q.size"
          :total="total"
          :page-sizes="[10, 20, 50, 100]"
          layout="total, sizes, prev, pager, next"
          @current-change="load"
          @size-change="reload"
        />
      </div>
    </div>

    <!-- 详情:参数可能很长,用抽屉看完整内容,不占表格宽度 -->
    <el-drawer v-model="detailVisible" title="操作详情" size="560px">
      <template v-if="current">
        <el-descriptions :column="1" border size="small">
          <el-descriptions-item label="时间">{{ current.createTime }}</el-descriptions-item>
          <el-descriptions-item label="模块">{{ current.title }}</el-descriptions-item>
          <el-descriptions-item label="类型">{{ current.businessTypeText }}</el-descriptions-item>
          <el-descriptions-item label="结果">
            <el-tag :type="current.status === 1 ? 'success' : 'danger'" size="small">
              {{ current.statusText }}
            </el-tag>
          </el-descriptions-item>
          <el-descriptions-item label="操作人">
            {{ current.operName || '—' }}<span v-if="current.operId"> (id={{ current.operId }})</span>
          </el-descriptions-item>
          <el-descriptions-item label="接口">
            <span class="kj-mono">{{ current.requestMethod }} {{ current.requestUri }}</span>
          </el-descriptions-item>
          <el-descriptions-item label="方法">
            <span class="kj-mono">{{ current.method }}</span>
          </el-descriptions-item>
          <el-descriptions-item label="IP">{{ current.ip || '—' }}</el-descriptions-item>
          <el-descriptions-item label="耗时">{{ current.costMs }} ms</el-descriptions-item>
        </el-descriptions>

        <h3 class="block-title">请求参数(已脱敏)</h3>
        <pre class="params">{{ prettyParams }}</pre>

        <template v-if="current.errorMsg">
          <h3 class="block-title">错误信息</h3>
          <pre class="params error">{{ current.errorMsg }}</pre>
        </template>
      </template>
    </el-drawer>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { Search } from '@element-plus/icons-vue'
import { listOperLogs } from '@/api/operLog'

const loading = ref(false)
const rows = ref([])
const total = ref(0)
const q = reactive({ page: 1, size: 20, keyword: '', status: null })

const detailVisible = ref(false)
const current = ref(null)

/** 参数是 JSON 字符串:能解析就美化,解析不了原样显示,绝不因为格式化失败把详情吞掉 */
const prettyParams = computed(() => {
  const raw = current.value?.params
  if (!raw) return '(无参数)'
  try {
    return JSON.stringify(JSON.parse(raw), null, 2)
  } catch (e) {
    return raw
  }
})

function typeTag(code) {
  return { 1: 'success', 2: 'warning', 3: 'danger', 4: 'info' }[code] || 'info'
}

async function load() {
  loading.value = true
  try {
    const data = await listOperLogs({
      page: q.page,
      size: q.size,
      keyword: q.keyword || undefined,
      status: q.status === null || q.status === '' ? undefined : q.status,
    })
    rows.value = data?.list || []
    total.value = data?.total || 0
  } finally {
    loading.value = false
  }
}

function reload() {
  q.page = 1
  load()
}

function reset() {
  q.keyword = ''
  q.status = null
  reload()
}

function open(row) {
  current.value = row
  detailVisible.value = true
}

onMounted(load)
</script>

<style scoped>
.kj-filter {
  display: flex;
  gap: 10px;
  align-items: center;
  margin-bottom: 14px;
}
.pager {
  display: flex;
  justify-content: flex-end;
  margin-top: 14px;
}
.slow {
  color: var(--el-color-warning);
  font-weight: 600;
}
.block-title {
  margin: 20px 0 8px;
  font-size: 14px;
  font-weight: 600;
}
.params {
  margin: 0;
  padding: 12px;
  background: var(--el-fill-color-light);
  border-radius: 6px;
  font-size: 12px;
  line-height: 1.6;
  white-space: pre-wrap;
  word-break: break-all;
  max-height: 320px;
  overflow: auto;
}
.params.error {
  color: var(--el-color-danger);
}
</style>
