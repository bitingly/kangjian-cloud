<template>
  <div class="c-layout">
    <header class="c-nav">
      <div class="c-nav-inner">
        <router-link to="/" class="c-logo">
          <span class="c-logo-dot"></span>
          <span>康检云</span>
        </router-link>

        <nav class="c-menu">
          <router-link to="/">首页</router-link>
          <router-link to="/packages">体检套餐</router-link>
          <router-link to="/orders">我的订单</router-link>
          <router-link to="/appointments">我的预约</router-link>
          <router-link to="/reports">我的报告</router-link>
        </nav>

        <div class="c-right">
          <el-badge :value="cart.totalCount" :hidden="cart.totalCount === 0" :offset="[0, 4]">
            <el-button text @click="$router.push('/cart')">
              <el-icon><ShoppingCart /></el-icon>&nbsp;购物车
            </el-button>
          </el-badge>

          <el-dropdown v-if="user.isLogin" trigger="click" @command="onCommand">
            <span class="c-user">
              <el-icon><User /></el-icon>&nbsp;{{ user.userName }}
              <el-icon><ArrowDown /></el-icon>
            </span>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item command="profile">个人中心</el-dropdown-item>
                <el-dropdown-item command="family">家庭成员</el-dropdown-item>
                <el-dropdown-item divided command="logout">退出登录</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>

          <el-button v-else type="primary" size="small" @click="$router.push('/login')">登录 / 注册</el-button>
        </div>
      </div>
    </header>

    <main class="c-main">
      <router-view />
    </main>

    <footer class="c-footer">
      康检云 · 健康体检双系统(教学演示项目,数据均为虚构) · Spring Boot 3 + Vue 3 + Element Plus
    </footer>
  </div>
</template>

<script setup>
import { onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useUserStore } from '@/store/user'
import { useCartStore } from '@/store/cart'

const user = useUserStore()
const cart = useCartStore()
const router = useRouter()

function onCommand(cmd) {
  if (cmd === 'logout') {
    user.logout()
    ElMessage.success('已退出登录')
    router.push('/')
  } else if (cmd === 'profile') {
    router.push('/profile')
  } else if (cmd === 'family') {
    router.push('/profile/family')
  }
}

onMounted(() => {
  if (user.isLogin) cart.load().catch(() => {})
})
</script>

<style scoped>
.c-layout { min-height: 100%; display: flex; flex-direction: column; }

.c-nav {
  background: #fff;
  border-bottom: 1px solid var(--kj-line);
  position: sticky;
  top: 0;
  z-index: 100;
}
.c-nav-inner {
  max-width: 1180px;
  margin: 0 auto;
  padding: 0 20px;
  height: 60px;
  display: flex;
  align-items: center;
  gap: 28px;
}
.c-logo {
  display: flex;
  align-items: center;
  gap: 8px;
  font-weight: 700;
  font-size: 17px;
  color: var(--el-color-primary);
  text-decoration: none;
}
.c-logo-dot {
  width: 18px; height: 18px; border-radius: 50%;
  background: linear-gradient(135deg, #0e9f6e, #4dba94);
  display: inline-block;
}
.c-menu { display: flex; gap: 2px; }
.c-menu a {
  padding: 7px 14px;
  border-radius: 7px;
  color: var(--kj-text-2);
  font-size: 14px;
  text-decoration: none;
  transition: all 0.15s;
}
.c-menu a:hover { background: var(--el-color-primary-light-9); color: var(--el-color-primary); }
.c-menu a.router-link-exact-active { background: var(--el-color-primary-light-9); color: var(--el-color-primary); font-weight: 600; }

.c-right { margin-left: auto; display: flex; align-items: center; gap: 14px; }
.c-user {
  display: flex; align-items: center; gap: 4px;
  cursor: pointer; font-size: 13.5px; color: var(--kj-text-2);
  outline: none;
}
.c-user:hover { color: var(--el-color-primary); }

.c-main { flex: 1; }

.c-footer {
  border-top: 1px solid var(--kj-line);
  background: #fff;
  color: var(--kj-text-2);
  font-size: 12.5px;
  text-align: center;
  padding: 18px 20px;
}
</style>
