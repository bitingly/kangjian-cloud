<template>
  <div class="kj-container">
    <h1 class="kj-page-title">体检套餐</h1>
    <p class="kj-page-sub">共 {{ total }} 个套餐 · 支持按分类、关键词筛选</p>

    <!-- 筛选栏 -->
    <div class="kj-card kj-mb">
      <div class="kj-card-body filter-bar">
        <div class="filter-item">
          <span class="filter-label">分类</span>
          <el-radio-group v-model="query.categoryId" size="small" @change="load">
            <el-radio-button label="">全部</el-radio-button>
            <el-radio-button v-for="c in categories" :key="c.id" :label="c.id">{{ c.name }}</el-radio-button>
          </el-radio-group>
        </div>
        <div class="filter-item">
          <span class="filter-label">排序</span>
          <el-radio-group v-model="query.sortBy" size="small" @change="load">
            <el-radio-button label="">默认</el-radio-button>
            <el-radio-button label="priceAsc">价格从低到高</el-radio-button>
            <el-radio-button label="priceDesc">价格从高到低</el-radio-button>
          </el-radio-group>
        </div>
        <div class="filter-item" style="margin-left: auto">
          <el-input
            v-model="query.keyword"
            placeholder="搜索套餐名称"
            clearable
            size="small"
            style="width: 220px"
            :prefix-icon="Search"
            @keyup.enter="load"
            @clear="load"
          />
          <el-button type="primary" size="small" @click="load">搜索</el-button>
        </div>
      </div>
    </div>

    <!-- 列表 -->
    <div v-loading="loading">
      <div v-if="list.length" class="kj-pkg-grid">
        <PackageCard v-for="p in list" :key="p.id" :pkg="p" />
      </div>
      <el-empty v-else description="没有找到符合条件的套餐" class="kj-empty" />
    </div>
  </div>
</template>

<script setup>
import { ref, reactive, onMounted } from 'vue'
import { Search } from '@element-plus/icons-vue'
import PackageCard from '@/components/PackageCard.vue'
import { listPackages, listCategories } from '@/api/package'

const loading = ref(false)
const list = ref([])
const total = ref(0)
const categories = ref([])

const query = reactive({ categoryId: '', keyword: '', sortBy: '' })

async function load() {
  loading.value = true
  try {
    const res = await listPackages({ ...query })
    list.value = res.list || []
    total.value = res.total || 0
  } catch (e) {
    // 接口出错时不要白屏,清空列表即可(错误提示由 request.js 统一弹)
    console.warn('[PackageList] 套餐加载失败:', e?.message || e)
    list.value = []
    total.value = 0
  } finally {
    loading.value = false
  }
}

onMounted(async () => {
  // ★ 先加载套餐:不能被分类接口的失败拖累
  load()
  try {
    categories.value = (await listCategories()) || []
  } catch (e) {
    console.warn('[PackageList] 分类加载失败:', e?.message || e)
    categories.value = []
  }
})
</script>

<style scoped>
.filter-bar { display: flex; flex-direction: column; gap: 12px; }
.filter-item { display: flex; align-items: center; gap: 10px; }
.filter-label { color: var(--kj-text-2); font-size: 13px; width: 34px; flex: 0 0 auto; }
</style>
