<template>
  <div class="kj-container">
    <h1 class="kj-page-title">{{ title }}</h1>
    <p class="kj-page-sub">{{ sub || `数据来自 /api/admin/${domain}` }}</p>

    <div class="kj-card">
      <!-- 筛选条 -->
      <div class="kj-filter">
        <el-input
          v-model="q.keyword"
          :placeholder="placeholder || '关键词搜索'"
          clearable
          style="width: 220px"
          :prefix-icon="Search"
          @keyup.enter="load"
          @clear="load"
        />
        <el-select v-if="statusOptions.length" v-model="q.status" placeholder="状态" clearable style="width: 130px" @change="load">
          <el-option v-for="s in statusOptions" :key="s" :label="s" :value="s" />
        </el-select>
        <el-button type="primary" @click="load">查询</el-button>
        <el-button @click="reset">重置</el-button>
        <div style="margin-left: auto">
          <el-button v-if="canWrite" type="primary" @click="openCreate">
            <el-icon><Plus /></el-icon>&nbsp;新增
          </el-button>
        </div>
      </div>

      <!-- 表格 -->
      <el-table v-loading="loading" :data="rows" size="default">
        <el-table-column
          v-for="c in columns"
          :key="c.prop"
          :prop="c.prop"
          :label="c.label"
          :width="c.width"
          :min-width="c.minWidth"
          show-overflow-tooltip
        >
          <template #default="{ row }">
            <el-tag v-if="c.tag" :type="statusType(row[c.prop])" effect="light" size="small">
              {{ row[c.prop] }}
            </el-tag>
            <span v-else-if="c.money" class="kj-mono">{{ money(row[c.prop]) }}</span>
            <span v-else-if="c.mask === 'phone'" class="kj-mono">{{ maskPhone(row[c.prop]) }}</span>
            <span v-else-if="c.mask === 'idCard'" class="kj-mono">{{ maskIdCard(row[c.prop]) }}</span>
            <span v-else-if="c.emoji" class="kj-emoji">{{ row[c.prop] }}</span>
            <span v-else-if="c.format">{{ c.format(row[c.prop]) }}</span>
            <span v-else>{{ row[c.prop] ?? '—' }}</span>
          </template>
        </el-table-column>

        <el-table-column label="操作" width="150" fixed="right">
          <template #default="{ row }">
            <slot name="actions" :row="row">
              <el-button v-if="canWrite" text type="primary" size="small" @click="openEdit(row)">编辑</el-button>
              <el-button v-if="canWrite" text type="danger" size="small" @click="onDelete(row)">删除</el-button>
              <span v-if="!canWrite" class="kj-muted">—</span>
            </slot>
          </template>
        </el-table-column>
      </el-table>

      <div class="kj-pager">
        <el-pagination
          v-model:current-page="q.page"
          v-model:page-size="q.size"
          :total="total"
          :page-sizes="[10, 20, 50]"
          layout="total, sizes, prev, pager, next, jumper"
          @change="load"
        />
      </div>
    </div>

    <!-- 新增 / 编辑弹窗 -->
    <el-dialog v-model="dlg.visible" :title="dlg.mode === 'create' ? '新增' : '编辑'" width="560px">
      <el-form :model="dlg.form" label-width="110px">
        <el-form-item v-for="c in formColumns" :key="c.prop" :label="c.label">
          <el-select v-if="c.options" v-model="dlg.form[c.prop]" style="width: 100%">
            <el-option v-for="o in c.options" :key="o" :label="o" :value="o" />
          </el-select>
          <el-input-number v-else-if="c.number" v-model="dlg.form[c.prop]" style="width: 100%" />
          <el-input v-else v-model="dlg.form[c.prop]" :type="c.textarea ? 'textarea' : 'text'" :rows="c.textarea ? 4 : 1" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dlg.visible = false">取消</el-button>
        <el-button type="primary" :loading="dlg.loading" @click="onSubmit">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Search, Plus } from '@element-plus/icons-vue'
import * as crud from '@/api/crud'
import { money, maskPhone, maskIdCard, statusType } from '@/utils/format'
import { useUserStore } from '@/store/user'

const props = defineProps({
  /** 后端业务域名,对应 /api/admin/{domain} */
  domain: { type: String, required: true },
  title: { type: String, required: true },
  sub: { type: String, default: '' },
  placeholder: { type: String, default: '' },
  /** 列配置:prop / label / width / minWidth / tag / money / mask / format / options / number / textarea */
  columns: { type: Array, required: true },
  /** 状态下拉候选 */
  statusOptions: { type: Array, default: () => [] },
  /** 只读(日志类页面) */
  readonly: { type: Boolean, default: false },
})

const user = useUserStore()

/**
 * 能不能写:后端权限点 admin:{domain}:write。
 * 12 个业务页共用这一个组件,所以权限判断只写在这里 —— 各页面不用再传一次。
 * 注意这只是"把按钮藏起来":真正拦请求的是服务端 PermissionInterceptor,
 * 手动构造 DELETE 请求照样会被 403。
 */
const canWrite = computed(() => !props.readonly && user.hasPerm(`admin:${props.domain}:write`))

const loading = ref(false)
const rows = ref([])
const total = ref(0)
const q = reactive({ page: 1, size: 10, keyword: '', status: '' })

const formColumns = computed(() => props.columns.filter((c) => c.form !== false && c.prop !== 'id'))

const dlg = reactive({ visible: false, mode: 'create', loading: false, form: {}, id: null })

async function load() {
  loading.value = true
  try {
    const res = await crud.list(props.domain, { ...q })
    rows.value = res.list || []
    total.value = res.total || 0
  } finally {
    loading.value = false
  }
}

function reset() {
  q.keyword = ''
  q.status = ''
  q.page = 1
  load()
}

function openCreate() {
  dlg.mode = 'create'
  dlg.id = null
  dlg.form = {}
  props.columns.forEach((c) => {
    if (c.form !== false && c.prop !== 'id') dlg.form[c.prop] = c.options ? c.options[0] : c.number ? 0 : ''
  })
  dlg.visible = true
}

function openEdit(row) {
  dlg.mode = 'edit'
  dlg.id = row.id
  dlg.form = { ...row }
  dlg.visible = true
}

async function onSubmit() {
  dlg.loading = true
  try {
    if (dlg.mode === 'create') await crud.create(props.domain, dlg.form)
    else await crud.update(props.domain, dlg.id, dlg.form)
    ElMessage.success('保存成功')
    dlg.visible = false
    load()
  } finally {
    dlg.loading = false
  }
}

async function onDelete(row) {
  await ElMessageBox.confirm('确定删除这条记录?', '提示', { type: 'warning' })
  await crud.remove(props.domain, row.id)
  ElMessage.success('已删除')
  load()
}

onMounted(load)
</script>
