<template>
  <div class="kj-container">
    <el-page-header content="家庭成员" @back="$router.back()" style="margin-bottom: 8px" />
    <p class="kj-page-sub">给家人下单体检时可直接选择家庭成员,订单与报告按成员维度归档</p>

    <div class="kj-card">
      <div class="kj-card-head">
        <span>成员列表({{ list.length }})</span>
        <el-button type="primary" size="small" @click="dlg.visible = true">
          <el-icon><Plus /></el-icon>&nbsp;新增成员
        </el-button>
      </div>

      <div v-loading="loading">
        <el-table v-if="list.length" :data="list">
          <el-table-column prop="name" label="姓名" width="120" />
          <el-table-column prop="relation" label="与本人关系" width="130">
            <template #default="{ row }">
              <el-tag size="small" effect="plain">{{ row.relation }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column label="性别" width="90">
            <template #default="{ row }">{{ row.gender === 1 ? '男' : '女' }}</template>
          </el-table-column>
          <el-table-column prop="age" label="年龄" width="90" />
          <el-table-column prop="phone" label="手机号" width="150">
            <template #default="{ row }">
              <span class="kj-mono">{{ maskPhone(row.phone) }}</span>
            </template>
          </el-table-column>
          <el-table-column prop="idCard" label="身份证" min-width="180">
            <template #default="{ row }">
              <span class="kj-mono">{{ row.idCard }}</span>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="100">
            <template #default="{ row }">
              <el-button text type="danger" size="small" @click="onRemove(row)">删除</el-button>
            </template>
          </el-table-column>
        </el-table>
        <el-empty v-else description="还没有添加家庭成员" class="kj-empty" />
      </div>
    </div>

    <el-dialog v-model="dlg.visible" title="新增家庭成员" width="440px">
      <el-form :model="form" label-width="90px">
        <el-form-item label="姓名" required>
          <el-input v-model="form.name" placeholder="请输入姓名" />
        </el-form-item>
        <el-form-item label="关系" required>
          <el-select v-model="form.relation" placeholder="选择关系" style="width: 100%">
            <el-option v-for="r in relations" :key="r" :label="r" :value="r" />
          </el-select>
        </el-form-item>
        <el-form-item label="性别">
          <el-radio-group v-model="form.gender">
            <el-radio :label="1">男</el-radio>
            <el-radio :label="0">女</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="年龄">
          <el-input-number v-model="form.age" :min="0" :max="120" />
        </el-form-item>
        <el-form-item label="手机号">
          <el-input v-model="form.phone" maxlength="11" placeholder="选填" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dlg.visible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="onAdd">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus } from '@element-plus/icons-vue'
import { listFamily, addFamily, removeFamily } from '@/api/profile'
import { maskPhone } from '@/utils/format'

const loading = ref(false)
const saving = ref(false)
const list = ref([])
const relations = ['父亲', '母亲', '配偶', '子女', '其他']

const dlg = reactive({ visible: false })
const form = reactive({ name: '', relation: '母亲', gender: 0, age: 55, phone: '' })

async function load() {
  loading.value = true
  try {
    list.value = await listFamily()
  } finally {
    loading.value = false
  }
}

async function onAdd() {
  if (!form.name) return ElMessage.warning('请输入姓名')
  saving.value = true
  try {
    await addFamily({ ...form })
    ElMessage.success('已添加')
    dlg.visible = false
    Object.assign(form, { name: '', relation: '母亲', gender: 0, age: 55, phone: '' })
    load()
  } finally {
    saving.value = false
  }
}

async function onRemove(row) {
  await ElMessageBox.confirm(`确定删除成员「${row.name}」?`, '提示', { type: 'warning' })
  await removeFamily(row.id)
  ElMessage.success('已删除')
  load()
}

onMounted(load)
</script>
