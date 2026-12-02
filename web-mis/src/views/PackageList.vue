<template>
  <div class="kj-container">
    <h1 class="kj-page-title">套餐管理</h1>
    <p class="kj-page-sub">三层结构:套餐 → 检查组 → 检查项;支持上下架,改价后缓存自动失效</p>

    <div class="kj-card">
      <div class="kj-filter">
        <el-select v-model="q.status" placeholder="上下架" clearable style="width: 130px" @change="load">
          <el-option label="上线" value="上线" />
          <el-option label="下线" value="下线" />
        </el-select>
        <el-input v-model="q.keyword" placeholder="套餐名称" clearable style="width: 220px" @keyup.enter="load" @clear="load" />
        <el-button type="primary" @click="load">查询</el-button>
        <el-button @click="reset">重置</el-button>
        <div style="margin-left: auto">
          <el-button type="primary" @click="$router.push('/package/edit/new')">
            <el-icon><Plus /></el-icon>&nbsp;新建套餐
          </el-button>
        </div>
      </div>

      <el-table v-loading="loading" :data="rows">
        <el-table-column prop="name" label="套餐名称" min-width="190" />
        <el-table-column prop="category" label="分类" width="130">
          <template #default="{ row }"><el-tag size="small" effect="plain">{{ row.category }}</el-tag></template>
        </el-table-column>
        <el-table-column label="价格" width="150">
          <template #default="{ row }">
            <span class="price">¥{{ row.price }}</span>
            <span class="del">¥{{ row.originPrice }}</span>
          </template>
        </el-table-column>
        <el-table-column label="结构" width="150">
          <template #default="{ row }">{{ row.groupCount }} 组 / {{ row.itemCount }} 项</template>
        </el-table-column>
        <el-table-column prop="sales" label="销量" width="90" />
        <el-table-column label="状态" width="100">
          <template #default="{ row }">
            <el-tag :type="row.status === '上线' ? 'success' : 'info'" effect="light">{{ row.status }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="updatedAt" label="更新时间" width="130" />
        <el-table-column label="操作" width="210" fixed="right">
          <template #default="{ row }">
            <el-button text type="primary" size="small" @click="$router.push(`/package/edit/${row.id}`)">编辑</el-button>
            <el-button text :type="row.status === '上线' ? 'warning' : 'success'" size="small" @click="toggle(row)">
              {{ row.status === '上线' ? '下架' : '上架' }}
            </el-button>
            <el-button text type="danger" size="small" @click="onDelete(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>

      <div class="kj-pager">
        <el-pagination v-model:current-page="q.page" v-model:page-size="q.size" :total="total"
          :page-sizes="[10, 20, 50]" layout="total, sizes, prev, pager, next" @change="load" />
      </div>
    </div>
  </div>
</template>

<script setup>
import { ref, reactive, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus } from '@element-plus/icons-vue'
import * as crud from '@/api/crud'

const loading = ref(false)
const rows = ref([])
const total = ref(0)
const q = reactive({ page: 1, size: 10, keyword: '', status: '' })

async function load() {
  loading.value = true
  try {
    const res = await crud.list('package', { ...q })
    rows.value = res.list || []
    total.value = res.total || 0
  } finally {
    loading.value = false
  }
}

function reset() {
  Object.assign(q, { page: 1, keyword: '', status: '' })
  load()
}

async function toggle(row) {
  const next = row.status === '上线' ? '下线' : '上线'
  await crud.update('package', row.id, { status: next })
  ElMessage.success(`已${next === '上线' ? '上架' : '下架'},缓存已失效`)
  load()
}

async function onDelete(row) {
  await ElMessageBox.confirm(`确定删除套餐「${row.name}」?`, '提示', { type: 'warning' })
  await crud.remove('package', row.id)
  ElMessage.success('已删除')
  load()
}

onMounted(load)
</script>

<style scoped>
.price { color: #dc2626; font-weight: 700; }
.del { color: var(--kj-text-2); text-decoration: line-through; font-size: 12.5px; margin-left: 6px; }
</style>
