<template>
  <div class="login-page">
    <div class="login-card">
      <div class="brand">
        <span class="dot"></span>
        <span>康检云</span>
      </div>
      <p class="slogan">在线选套餐 · 预约到店 · 报告云端查看</p>

      <el-tabs v-model="tab" class="tabs">
        <!-- ============ 登录 ============ -->
        <el-tab-pane label="登录" name="login">
          <el-form :model="loginForm" label-position="top" @submit.prevent>
            <el-form-item label="邮箱 / 用户名">
              <el-input v-model="loginForm.account" size="large" placeholder="请输入邮箱或用户名" clearable />
            </el-form-item>
            <el-form-item label="密码">
              <!-- 72 = BCrypt 实际处理的字节上限,后端 LoginDTO 也按 72 校验 -->
              <el-input v-model="loginForm.password" type="password" size="large" maxlength="72"
                        placeholder="请输入密码" show-password @keyup.enter="onLogin" />
            </el-form-item>
            <el-button type="primary" size="large" class="submit" :loading="loading" @click="onLogin">
              登 录
            </el-button>
            <p class="tip">
              还没有账号?<el-link type="primary" @click="tab = 'register'">去注册</el-link>
            </p>
          </el-form>
        </el-tab-pane>

        <!-- ============ 注册 ============ -->
        <el-tab-pane label="注册" name="register">
          <el-form :model="regForm" label-position="top" @submit.prevent>
            <el-form-item label="用户名">
              <el-input v-model="regForm.username" size="large" placeholder="3~20 位字母、数字或下划线" clearable />
            </el-form-item>
            <el-form-item label="邮箱">
              <el-input v-model="regForm.email" size="large" placeholder="用于接收验证码" clearable />
            </el-form-item>
            <el-form-item label="验证码">
              <div class="code-row">
                <el-input v-model="regForm.code" size="large" placeholder="6 位验证码" maxlength="6" />
                <el-button size="large" :disabled="counting > 0" @click="onSendCode">
                  {{ counting > 0 ? counting + 's' : '获取验证码' }}
                </el-button>
              </div>
            </el-form-item>
            <!-- ★ 验证码已发送后的提醒(邮件是异步发的,失败时用户看不到报错,靠这句兜底) -->
            <p v-if="retryHint" class="hint">{{ retryHint }}</p>
            <el-form-item label="密码">
              <el-input v-model="regForm.password" type="password" size="large"
                        placeholder="6~20 位密码" show-password />
            </el-form-item>
            <el-form-item label="确认密码">
              <el-input v-model="regForm.confirmPassword" type="password" size="large"
                        placeholder="再输入一次密码" show-password @keyup.enter="onRegister" />
            </el-form-item>
            <el-button type="primary" size="large" class="submit" :loading="loading" @click="onRegister">
              注册并登录
            </el-button>
            <p class="tip">
              已有账号?<el-link type="primary" @click="tab = 'login'">去登录</el-link>
            </p>
          </el-form>
        </el-tab-pane>
      </el-tabs>
    </div>
  </div>
</template>

<script setup>
import { ref, reactive } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import { sendCode } from '@/api/auth'
import { useUserStore } from '@/store/user'

const router = useRouter()
const route = useRoute()
const user = useUserStore()

const tab = ref('login')
const loading = ref(false)
const counting = ref(0)
/** 后端返回的重发提醒(异步发信失败时用户看不到报错,靠它兜底) */
const retryHint = ref('')

const loginForm = reactive({ account: '', password: '' })
const regForm = reactive({
  username: '',
  email: '',
  code: '',
  password: '',
  confirmPassword: '',
})

const EMAIL_RE = /^[\w.-]+@[\w-]+(\.[\w-]+)+$/
const USERNAME_RE = /^[A-Za-z0-9_]{3,20}$/

/* ---------------- 登录 ---------------- */
async function onLogin() {
  if (!loginForm.account.trim()) return ElMessage.warning('请输入邮箱或用户名')
  if (!loginForm.password) return ElMessage.warning('请输入密码')

  loading.value = true
  try {
    await user.login(loginForm.account.trim(), loginForm.password)
    ElMessage.success('登录成功')
    router.replace(route.query.redirect || '/')
  } catch (e) {
    /* 错误提示由 request.js 统一处理 */
  } finally {
    loading.value = false
  }
}

/* ---------------- 发验证码 ---------------- */
async function onSendCode() {
  const email = regForm.email.trim()
  if (!EMAIL_RE.test(email)) return ElMessage.warning('请输入正确的邮箱')

  retryHint.value = ''
  const data = await sendCode(email)
  // ★ request.js 约定:业务失败不 reject,而是返回 [] —— 失败后绝不能提示"已发送"
  //   4xx 时 request.js 已经弹过红字;5xx / 网络异常它只进控制台,所以这里补一句,别让用户干等
  if (!data || typeof data !== 'object' || Array.isArray(data)) {
    ElMessage.error('验证码发送失败,请稍后重试')
    return
  }
  if (data.mockCode) {
    // 开发模式:后端没配 SMTP,直接把码回显并自动填上
    ElMessage.success('验证码:' + data.mockCode + '(开发模式,5 分钟内有效)')
    regForm.code = data.mockCode
  } else {
    ElMessage.success(data.tip || '验证码已发送到邮箱,请查收')
  }
  // ★ 显示后端给的"未收到怎么办"提示
  retryHint.value = data.retryHint || ''
  counting.value = 60
  const t = setInterval(() => {
    counting.value -= 1
    if (counting.value <= 0) clearInterval(t)
  }, 1000)
}

/* ---------------- 注册 ---------------- */
async function onRegister() {
  const { username, email, code, password, confirmPassword } = regForm
  if (!USERNAME_RE.test(username.trim())) return ElMessage.warning('用户名需 3~20 位字母、数字或下划线')
  if (!EMAIL_RE.test(email.trim())) return ElMessage.warning('请输入正确的邮箱')
  if (!/^\d{6}$/.test(code)) return ElMessage.warning('请输入 6 位验证码')
  if (password.length < 6 || password.length > 20) return ElMessage.warning('密码需 6~20 位')
  if (password !== confirmPassword) return ElMessage.warning('两次输入的密码不一致')

  loading.value = true
  try {
    await user.register({
      username: username.trim(),
      email: email.trim(),
      code,
      password,
      confirmPassword,
    })
    ElMessage.success('注册成功,已自动登录')
    router.replace(route.query.redirect || '/')
  } catch (e) {
    /* 错误提示由 request.js 统一处理 */
  } finally {
    loading.value = false
  }
}
</script>

<style scoped>
.login-page {
  min-height: 100vh;
  display: flex;
  align-items: center;
  justify-content: center;
  background: linear-gradient(135deg, #e8f7ef 0%, #f5fbf7 50%, #e6f4ff 100%);
  padding: 24px;
}
.login-card {
  width: 420px;
  max-width: 100%;
  background: #fff;
  border-radius: 16px;
  padding: 32px 32px 24px;
  box-shadow: 0 12px 40px rgba(16, 110, 70, 0.12);
}
.brand {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 22px;
  font-weight: 700;
  color: #1f9d63;
}
.brand .dot {
  width: 12px;
  height: 12px;
  border-radius: 50%;
  background: #1f9d63;
}
.slogan {
  margin: 6px 0 18px;
  color: #8a9a92;
  font-size: 13px;
}
.tabs {
  margin-top: 4px;
}
.code-row {
  display: flex;
  gap: 10px;
  width: 100%;
}
.code-row .el-input {
  flex: 1;
}
/* ★ 验证码提醒:橙色小字,紧跟验证码输入行 */
.hint {
  margin: -8px 0 14px;
  padding-left: 2px;
  font-size: 12px;
  line-height: 1.6;
  color: #e6a23c;
}
.submit {
  width: 100%;
  margin-top: 8px;
  border-radius: 10px;
}
.tip {
  margin-top: 14px;
  text-align: center;
  font-size: 13px;
  color: #8a9a92;
}
</style>
