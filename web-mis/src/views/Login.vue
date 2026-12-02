<template>
  <div class="mis-login">
    <div class="mis-login-card">
      <div class="mis-brand">
        <span class="mis-dot"></span>
        <span>康检云 · 管理端</span>
      </div>
      <p class="mis-sub">员工登录(MIS 端)</p>

      <el-form :model="form" label-position="top" @submit.prevent>
        <el-form-item label="账号">
          <el-input v-model="form.username" placeholder="请输入账号" :prefix-icon="User" size="large" />
        </el-form-item>
        <el-form-item label="密码">
          <el-input
            v-model="form.password"
            type="password"
            placeholder="请输入密码"
            :prefix-icon="Lock"
            size="large"
            show-password
            @keyup.enter="onLogin"
          />
        </el-form-item>

        <el-button type="primary" size="large" style="width: 100%" :loading="loading" @click="onLogin">
          登 录
        </el-button>
      </el-form>

      

      <p class="mis-tip">C 端客户登录请访问 http://localhost:5173</p>
    </div>
  </div>
</template>

<script setup>
import { ref, reactive } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import { User, Lock } from '@element-plus/icons-vue'
import { useUserStore } from '@/store/user'

const router = useRouter()
const route = useRoute()
const user = useUserStore()

const loading = ref(false)
const form = reactive({ username: 'admin', password: '123456' })

async function onLogin() {
  if (!form.username || !form.password) return ElMessage.warning('请输入账号和密码')
  loading.value = true
  try {
    await user.login(form.username, form.password)
    ElMessage.success('登录成功')
    router.replace(route.query.redirect || '/dashboard')
  } catch (e) {
    /* 已统一提示 */
  } finally {
    loading.value = false
  }
}
</script>

<style scoped>
.mis-login {
  height: 100vh;
  display: flex;
  align-items: center;
  justify-content: center;
  background: linear-gradient(135deg, #1f2d3d, #2a3b4d 60%, #0e9f6e);
  padding: 20px;
}
.mis-login-card {
  background: #fff;
  border-radius: 14px;
  box-shadow: 0 16px 48px rgba(0, 0, 0, 0.28);
  width: 100%;
  max-width: 400px;
  padding: 34px 30px 28px;
}
.mis-brand {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 9px;
  font-size: 19px;
  font-weight: 700;
  color: var(--el-color-primary);
}
.mis-dot {
  width: 20px; height: 20px; border-radius: 50%;
  background: linear-gradient(135deg, #0e9f6e, #4dba94);
}
.mis-sub { text-align: center; color: var(--kj-text-2); font-size: 13px; margin: 6px 0 20px; }
.mis-tip { text-align: center; color: var(--kj-text-2); font-size: 12px; margin: 16px 0 0; }
</style>
