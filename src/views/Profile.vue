<template>
  <div v-loading="loading" class="kj-container">
    <h1 class="kj-page-title">个人中心</h1>
    <p class="kj-page-sub">管理你的基本资料</p>

    <el-row :gutter="16">
      <el-col :xs="24" :md="15">
        <div class="kj-card">
          <div class="kj-card-head">
            <span>基本资料</span>
            <el-button v-if="!editing" text type="primary" @click="editing = true">编辑</el-button>
            <span v-else>
              <el-button size="small" @click="editing = false">取消</el-button>
              <el-button size="small" type="primary" :loading="saving" @click="onSave">保存</el-button>
            </span>
          </div>
          <div class="kj-card-body">
            <el-form :model="form" label-width="90px">
              <el-form-item label="姓名">
                <el-input v-model="form.name" :disabled="!editing" />
              </el-form-item>
              <el-form-item label="手机号">
                <el-input v-model="form.phone" :disabled="true" />
              </el-form-item>
              <el-form-item label="身份证">
                <el-input v-model="form.idCard" :disabled="true" placeholder="已脱敏,不可修改" />
              </el-form-item>
              <el-form-item label="性别">
                <!-- ★ 语义以库为准:0未知 / 1男 / 2女(后端 ProfileUpdateDTO 同此范围) -->
                <el-radio-group v-model="form.gender" :disabled="!editing">
                  <el-radio :label="1">男</el-radio>
                  <el-radio :label="2">女</el-radio>
                  <el-radio :label="0">未知</el-radio>
                </el-radio-group>
              </el-form-item>
              <el-form-item label="生日">
                <el-date-picker v-model="form.birthday" type="date" value-format="YYYY-MM-DD" :disabled="!editing" />
              </el-form-item>
              <el-form-item label="会员等级">
                <el-tag type="success" effect="light">{{ form.memberLevelName }}</el-tag>
              </el-form-item>
            </el-form>
          </div>
        </div>
      </el-col>

      <el-col :xs="24" :md="9">
        <div class="kj-card kj-mb">
          <div class="kj-card-head"><span>快捷入口</span></div>
          <div class="kj-card-body quick-list">
            <div class="quick-item" @click="$router.push('/orders')">
              <el-icon><Tickets /></el-icon><span>我的订单</span><el-icon class="arrow"><ArrowRight /></el-icon>
            </div>
            <div class="quick-item" @click="$router.push('/appointments')">
              <el-icon><Calendar /></el-icon><span>我的预约</span><el-icon class="arrow"><ArrowRight /></el-icon>
            </div>
            <div class="quick-item" @click="$router.push('/reports')">
              <el-icon><Document /></el-icon><span>我的报告</span><el-icon class="arrow"><ArrowRight /></el-icon>
            </div>
          </div>
        </div>

      </el-col>
    </el-row>
  </div>
</template>

<script setup>
import { ref, reactive, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { Tickets, Calendar, Document, UserFilled, ArrowRight } from '@element-plus/icons-vue'
import { getProfile, updateProfile } from '@/api/profile'

const loading = ref(false)
const saving = ref(false)
const editing = ref(false)
const form = reactive({
  name: '', phone: '', idCard: '', gender: 0, birthday: '', memberLevelName: '',
})

async function onSave() {
  saving.value = true
  try {
    const res = await updateProfile({ name: form.name, gender: form.gender, birthday: form.birthday })
    // ★ request.js 约定:保存失败返回 [] —— 不能提示"已保存",也不能悄悄退出编辑态
    //   (后端成功时返回 ProfileVO 对象,失败才是 [])
    if (!res || typeof res !== 'object' || Array.isArray(res)) {
      ElMessage.error('保存失败,资料未修改')
      return
    }
    // 用后端返回的(脱敏)数据回填,避免界面和后端不一致
    Object.assign(form, res)
    ElMessage.success('已保存')
    editing.value = false
  } finally {
    saving.value = false
  }
}

onMounted(async () => {
  loading.value = true
  try {
    Object.assign(form, await getProfile())
  } finally {
    loading.value = false
  }
})
</script>

<style scoped>
.quick-list { padding: 6px 0; }
.quick-item {
  display: flex; align-items: center; gap: 10px;
  padding: 12px 4px; cursor: pointer; border-bottom: 1px solid var(--kj-line);
  font-size: 14px; transition: color 0.15s;
}
.quick-item:last-child { border-bottom: none; }
.quick-item:hover { color: var(--el-color-primary); }
.quick-item span { flex: 1; }
.quick-item .arrow { color: var(--kj-text-2); }
.tag-list { display: flex; flex-wrap: wrap; gap: 8px; }
</style>
