<template>
  <div v-loading="loading" class="kj-container">
    <el-page-header content="套餐详情" @back="$router.back()" style="margin-bottom: 18px" />

    <template v-if="pkg">
      <div class="kj-card kj-mb">
        <div class="kj-card-body detail-top">
          <div class="detail-cover">{{ pkg.cover || '🩺' }}</div>
          <div class="detail-info">
            <h1 class="detail-name">{{ pkg.name }}</h1>
            <div class="detail-tags">
              <el-tag type="success" effect="light">{{ pkg.category }}</el-tag>
              <el-tag v-for="t in pkg.tags" :key="t" effect="plain">{{ t }}</el-tag>
            </div>
            <p class="kj-muted">{{ pkg.desc }}</p>
            <div class="detail-price">
              <span class="kj-price" style="font-size: 26px"><small>¥</small>{{ pkg.price }}</span>
              <span class="kj-del">原价 ¥{{ pkg.originPrice }}</span>
              <span class="kj-muted" style="margin-left: 10px">
                <template v-if="pkg.groupCount != null">
                  {{ pkg.groupCount }} 个检查组 / {{ pkg.itemCount ?? 0 }} 个检查项
                </template>
                <template v-else>项目明细见下方</template>
              </span>
            </div>
            <div class="detail-actions">
              <el-button type="primary" size="large" @click="onAddCart">
                <el-icon><ShoppingCart /></el-icon>&nbsp;加入购物车
              </el-button>
              <el-button size="large" @click="onBuyNow">立即购买</el-button>
            </div>
          </div>
        </div>
      </div>

      <!-- 三层结构:套餐 → 检查组 → 检查项 -->
      <div class="kj-card">
        <div class="kj-card-head">
          <span>
            体检项目<template v-if="pkg.groupCount != null">({{ pkg.groupCount }} 个检查组 / {{ pkg.itemCount ?? 0 }} 个检查项)</template>
          </span>
        </div>
        <div class="kj-card-body">
          <el-collapse v-if="pkg.groups?.length" v-model="activeGroups">
            <el-collapse-item v-for="g in pkg.groups" :key="g.name" :name="g.name">
              <template #title>
                <span class="group-title">{{ g.name }}</span>
                <el-tag size="small" effect="plain" style="margin-left: 8px">{{ (g.items || []).length }} 项</el-tag>
              </template>
              <el-table :data="g.items || []" size="small" border>
                <el-table-column type="index" label="#" width="50" />
                <el-table-column prop="itemName" label="检查项" min-width="180" />
                <el-table-column prop="unit" label="单位" width="110">
                  <template #default="{ row }">
                    <span class="kj-muted">{{ row.unit || '—' }}</span>
                  </template>
                </el-table-column>
                <el-table-column prop="refRange" label="参考范围" min-width="160">
                  <template #default="{ row }">
                    <span class="kj-muted">{{ row.refRange || '—' }}</span>
                  </template>
                </el-table-column>
              </el-table>
            </el-collapse-item>
          </el-collapse>
          <el-empty v-else description="暂无检查项目" :image-size="70" />
        </div>
      </div>
    </template>

    <el-empty v-else-if="!loading" description="套餐不存在" />
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { ShoppingCart } from '@element-plus/icons-vue'
import { getPackage } from '@/api/package'
import { useCartStore } from '@/store/cart'
import { useUserStore } from '@/store/user'

const route = useRoute()
const router = useRouter()
const cart = useCartStore()
const user = useUserStore()

const loading = ref(false)
const pkg = ref(null)
const activeGroups = ref([])

function requireLogin() {
  if (user.isLogin) return true
  ElMessage.warning('请先登录')
  router.push({ path: '/login', query: { redirect: route.fullPath } })
  return false
}

const adding = ref(false)

async function onAddCart() {
  if (!requireLogin() || adding.value) return
  adding.value = true
  try {
    const ok = await cart.add(pkg.value.id)
    if (ok) ElMessage.success('已加入购物车')
  } finally {
    adding.value = false
  }
}

async function onBuyNow() {
  if (!requireLogin() || adding.value) return
  adding.value = true
  try {
    const ok = await cart.add(pkg.value.id)
    if (ok) router.push('/cart')
  } finally {
    adding.value = false
  }
}

onMounted(async () => {
  loading.value = true
  try {
    pkg.value = await getPackage(route.params.id)
    activeGroups.value = (pkg.value.groups || []).map((g) => g.name)
  } finally {
    loading.value = false
  }
})
</script>

<style scoped>
.detail-top { display: flex; gap: 24px; flex-wrap: wrap; }
.detail-cover {
  width: 160px; height: 160px; border-radius: 12px; flex: 0 0 auto;
  background: linear-gradient(135deg, #ecf8f3, #d3f0e3);
  display: flex; align-items: center; justify-content: center; font-size: 64px;
}
.detail-info { flex: 1 1 320px; }
.detail-name { margin: 0 0 8px; font-size: 22px; }
.detail-tags { display: flex; flex-wrap: wrap; gap: 6px; margin-bottom: 10px; }
.detail-price { display: flex; align-items: baseline; gap: 8px; margin: 14px 0; }
.detail-actions { display: flex; gap: 12px; }
.group-title { font-weight: 600; }
</style>
