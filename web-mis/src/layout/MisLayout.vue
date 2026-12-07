<template>
  <el-container class="mis-root">
    <!-- 侧边栏 -->
    <el-aside :width="collapsed ? '64px' : '220px'" class="mis-aside">
      <div class="mis-logo" @click="$router.push('/dashboard')">
        <span class="mis-logo-dot"></span>
        <span v-show="!collapsed" class="mis-logo-text">康检云管理端</span>
      </div>

      <el-menu
        :default-active="route.path"
        :collapse="collapsed"
        :collapse-transition="false"
        background-color="#1f2d3d"
        text-color="#c0ccda"
        active-text-color="#ffffff"
        router
        class="mis-menu"
      >
        <template v-for="(items, group) in groupedMenu" :key="group">
          <el-menu-item-group :title="collapsed ? '' : group">
            <el-menu-item
              v-for="m in items"
              :key="m.path"
              :index="m.path"
            >
              <el-icon><component :is="m.icon" /></el-icon>
              <template #title>{{ m.title }}</template>
            </el-menu-item>
          </el-menu-item-group>
        </template>
      </el-menu>
    </el-aside>

    <el-container>
      <!-- 顶栏 -->
      <el-header class="mis-header">
        <div class="mis-header-left">
          <el-icon class="fold-btn" @click="collapsed = !collapsed">
            <component :is="collapsed ? 'Expand' : 'Fold'" />
          </el-icon>
          <el-breadcrumb separator="/">
            <el-breadcrumb-item :to="{ path: '/dashboard' }">首页</el-breadcrumb-item>
            <el-breadcrumb-item v-if="route.meta.menu?.group">{{ route.meta.menu.group }}</el-breadcrumb-item>
            <el-breadcrumb-item>{{ route.meta.title }}</el-breadcrumb-item>
          </el-breadcrumb>
        </div>

        <div class="mis-header-right">
                    <el-dropdown trigger="click" @command="onCommand">
            <span class="mis-user">
              <el-avatar :size="26" style="background: var(--el-color-primary)">管</el-avatar>
              <span>{{ user.realName }}</span>
              <el-icon><ArrowDown /></el-icon>
            </span>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item command="logout">退出登录</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </div>
      </el-header>

      <el-main class="mis-main">
        <router-view />
      </el-main>
    </el-container>
  </el-container>
</template>

<script setup>
import { ref, computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useUserStore } from '@/store/user'

const route = useRoute()
const router = useRouter()
const user = useUserStore()
const collapsed = ref(false)

/** 侧边栏菜单:从路由表 meta.menu 自动生成,顺序照设计文档 2.4 */
const ICONS = {
  '工作台': 'Odometer',
  '体检业务': 'FirstAidKit',
  '商品中心': 'Goods',
  '客户中心': 'User',
  '营销中心': 'Present',
  '数据中心': 'DataLine',
  '系统管理': 'Setting',
}

/**
 * 菜单 → 权限点。与后端 PermissionInterceptor.DOMAINS、V21 种子里 sys_menu.perms 一一对应。
 * 菜单项没有权限点(或当前账号无权)就不渲染:没有 admin:rule:read 的运营账号,
 * 侧边栏里就不该出现「定价规则」—— 点进去也是一片 403,不如不显示。
 */
const PATH_PERM = {
  '/dashboard': 'admin:dashboard:read',
  '/appointment/list': 'admin:appointment:read',
  '/checkin': 'admin:checkin:read',
  '/queue/screen': 'admin:queue:read',
  '/report/list': 'admin:report:read',
  '/package/list': 'admin:package:read',
  '/category': 'admin:category:read',
  '/store': 'admin:store:read',
  '/schedule': 'admin:schedule:read',
  '/customer/list': 'admin:customer:read',
  '/coupon': 'admin:coupon:read',
  '/activity': 'admin:activity:read',
  '/rule': 'admin:rule:read',
  '/stats': 'admin:stats:read',
  '/system/user': 'admin:user:read',
  // 操作日志只有超管能看(operator 没有这个权限点):审计流水会暴露别人的操作
  '/system/oper-log': 'admin:oper-log:read',
}

const groupedMenu = computed(() => {
  const groups = {}
  for (const r of router.getRoutes()) {
    if (!r.meta?.menu) continue
    // 没配权限点的菜单项视为公开(比如新增页面忘了配),配了就必须通过
    if (PATH_PERM[r.path] && !user.hasPerm(PATH_PERM[r.path])) continue
    const g = r.meta.menu.group
    groups[g] = groups[g] || { _items: [] }
    // 只挑每个分组的第一个页面进菜单(子页面从列表页点进去)
    if (!groups[g]._items.some((x) => x.path === r.path)) groups[g]._items.push(r)
  }
  // 整理成 { 分组名: [{path, title, icon}] }
  const out = {}
  for (const [name, obj] of Object.entries(groups)) {
    const primary = obj._items.filter((r) => !r.path.includes('/edit/') && !r.path.match(/^\/customer\/\d/))
    out[name] = primary.map((r) => ({
      path: r.path,
      title: r.meta.title,
      icon: ICONS[name] || 'Menu',
    }))
  }
  return out
})

function onCommand(cmd) {
  if (cmd === 'logout') {
    user.logout()
    ElMessage.success('已退出登录')
    router.push('/login')
  }
}
</script>

<style scoped>
.mis-root { height: 100vh; }

.mis-aside {
  background: #1f2d3d;
  transition: width 0.2s;
  overflow-x: hidden;
  display: flex;
  flex-direction: column;
}
.mis-logo {
  height: 56px;
  display: flex;
  align-items: center;
  gap: 9px;
  padding: 0 18px;
  cursor: pointer;
  flex: 0 0 auto;
  border-bottom: 1px solid rgba(255, 255, 255, 0.06);
}
.mis-logo-dot {
  width: 22px; height: 22px; border-radius: 50%; flex: 0 0 auto;
  background: linear-gradient(135deg, #0e9f6e, #4dba94);
}
.mis-logo-text { color: #fff; font-weight: 700; font-size: 15px; white-space: nowrap; }
.mis-menu { border-right: none; flex: 1; overflow-y: auto; }
.mis-menu :deep(.el-menu-item-group__title) {
  color: #7b8a9a !important;
  font-size: 11.5px;
  padding-left: 18px !important;
  padding-top: 10px;
}
.mis-menu :deep(.el-menu-item) { height: 42px; line-height: 42px; }
.mis-menu :deep(.el-menu-item:hover) { background: #2a3b4d !important; }
.mis-menu :deep(.el-menu-item.is-active) { background: #0e9f6e !important; }

.mis-header {
  height: 56px;
  background: #fff;
  border-bottom: 1px solid #eef0f3;
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0 18px;
}
.mis-header-left { display: flex; align-items: center; gap: 16px; }
.fold-btn { font-size: 18px; cursor: pointer; color: #5a6b7d; }
.mis-header-right { display: flex; align-items: center; gap: 14px; }
.mis-user { display: flex; align-items: center; gap: 8px; cursor: pointer; font-size: 13.5px; outline: none; }

.mis-main { background: #f5f7fa; padding: 0; overflow-y: auto; }
</style>
