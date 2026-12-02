<template>
  <div class="kj-pkg-card" @click="goDetail">
    <div class="kj-pkg-cover">{{ pkg.cover || '🩺' }}</div>
    <div class="kj-pkg-body">
      <div class="kj-pkg-name">{{ pkg.name }}</div>
      <div class="pkg-tags">
        <el-tag size="small" type="success" effect="light">{{ pkg.category }}</el-tag>
        <el-tag v-for="t in pkg.tags" :key="t" size="small" effect="plain">{{ t }}</el-tag>
      </div>
      <div class="kj-pkg-desc">{{ pkg.desc }}</div>
      <div class="kj-muted" style="font-size: 12.5px">
        <span v-if="pkg.groupCount">{{ pkg.groupCount }} 个检查组</span><span v-if="pkg.itemCount"> · {{ pkg.itemCount }} 个检查项</span>
      </div>
    </div>
    <div class="kj-pkg-foot">
      <div>
        <span class="kj-price"><small>¥</small>{{ pkg.price }}</span>
        <span class="kj-del">¥{{ pkg.originPrice }}</span>
      </div>
      <el-button type="primary" size="small" :loading="adding" @click.stop="onAdd">加入购物车</el-button>
    </div>
  </div>
</template>

<script setup>
import { ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useCartStore } from '@/store/cart'
import { useUserStore } from '@/store/user'

const props = defineProps({
  pkg: { type: Object, required: true },
})

const router = useRouter()
const cart = useCartStore()
const user = useUserStore()
const adding = ref(false)

function goDetail() {
  router.push(`/packages/${props.pkg.id}`)
}

async function onAdd() {
  if (!user.isLogin) {
    ElMessage.warning('请先登录')
    router.push({ path: '/login', query: { redirect: `/packages/${props.pkg.id}` } })
    return
  }
  if (adding.value) return
  adding.value = true
  try {
    // ★ 只有真的加进去了才提示成功(失败时 request.js 已经弹过具体原因)
    const ok = await cart.add(props.pkg.id)
    if (ok) ElMessage.success('已加入购物车')
  } finally {
    adding.value = false
  }
}
</script>

<style scoped>
.pkg-tags { display: flex; flex-wrap: wrap; gap: 6px; }
</style>