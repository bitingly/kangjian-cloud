<template>
  <div class="kj-container">
    <!-- 顶部横幅 -->
    <div class="kj-banner">
      <h1>康检云 · 让体检更省心</h1>
      <p>在线选套餐 · 预约到店 · 报告云端查看。当天出报告,全程可追溯。</p>
      <el-button type="default" size="large" style="margin-top: 18px" @click="$router.push('/packages')">
        立即选套餐
      </el-button>
    </div>

    <!-- 精选套餐 -->
    <div class="section-head">
      <div>
        <h2 class="section-title">精选体检套餐</h2>
        <p class="section-sub">按人群挑选,价格透明,无隐形消费</p>
      </div>
      <el-button text type="primary" @click="$router.push('/packages')">
        查看全部<el-icon><ArrowRight /></el-icon>
      </el-button>
    </div>

    <div v-loading="loading" class="kj-pkg-grid">
      <PackageCard v-for="p in packages" :key="p.id" :pkg="p" />
    </div>

    <!-- 服务流程 -->
    <h2 class="section-title" style="margin-top: 40px">四步完成一次体检</h2>
    <el-row :gutter="16" style="margin-top: 14px">
      <el-col v-for="(s, i) in steps" :key="i" :xs="24" :sm="12" :md="6">
        <div class="kj-card step-card">
          <div class="step-num">{{ i + 1 }}</div>
          <div class="step-title">{{ s.title }}</div>
          <div class="step-desc">{{ s.desc }}</div>
        </div>
      </el-col>
    </el-row>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { ArrowRight } from '@element-plus/icons-vue'
import PackageCard from '@/components/PackageCard.vue'
import { listPackages } from '@/api/package'

const loading = ref(false)
const packages = ref([])

const steps = [
  { title: '选套餐', desc: '按人群和需求挑选合适的体检套餐' },
  { title: '下单支付', desc: '选择门店、使用优惠券,在线完成支付' },
  { title: '预约到店', desc: '选日期和时段,凭签到码到店体检' },
  { title: '查看报告', desc: '检查完成并审核后,在线查看与下载报告' },
]

onMounted(async () => {
  loading.value = true
  try {
    const res = await listPackages({})
    packages.value = (res.list || []).slice(0, 3)
  } finally {
    loading.value = false
  }
})
</script>

<style scoped>
.section-head {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  margin-bottom: 16px;
}
.section-title { font-size: 18px; margin: 0 0 4px; }
.section-sub { color: var(--kj-text-2); font-size: 13px; margin: 0; }
.step-card { padding: 20px; text-align: center; }
.step-num {
  width: 34px; height: 34px; line-height: 34px; border-radius: 50%;
  background: var(--el-color-primary-light-9);
  color: var(--el-color-primary);
  font-weight: 700; margin: 0 auto 10px;
}
.step-title { font-weight: 600; margin-bottom: 4px; }
.step-desc { color: var(--kj-text-2); font-size: 12.5px; }
</style>
