<template>
  <div v-loading="loading" class="kj-container">
    <el-page-header :content="isNew ? '新建套餐' : '编辑套餐'" @back="$router.push('/package/list')" style="margin-bottom: 16px" />

    <el-row :gutter="14">
      <el-col :xs="24" :md="14">
        <div class="kj-card kj-mb">
          <div class="kj-card-head"><span>基本信息</span></div>
          <div class="kj-card-body">
            <el-form :model="form" label-width="100px">
              <el-form-item label="套餐名称" required>
                <el-input v-model="form.name" placeholder="如:入职体检套餐 A" />
              </el-form-item>
              <el-form-item label="分类" required>
                <el-select v-model="form.category" style="width: 100%">
                  <el-option v-for="c in categories" :key="c" :label="c" :value="c" />
                </el-select>
              </el-form-item>
              <el-form-item label="现价 / 原价">
                <el-input-number v-model="form.price" :min="0" style="width: 160px" />
                <span style="margin: 0 10px" class="kj-muted">原价</span>
                <el-input-number v-model="form.originPrice" :min="0" style="width: 160px" />
              </el-form-item>
              <el-form-item label="套餐说明">
                <el-input v-model="form.desc" type="textarea" :rows="3" placeholder="一句话说明适合人群" />
              </el-form-item>
              <el-form-item label="上下架">
                <el-radio-group v-model="form.status">
                  <el-radio label="上线">上线</el-radio>
                  <el-radio label="下线">下线</el-radio>
                </el-radio-group>
              </el-form-item>
            </el-form>
          </div>
        </div>
      </el-col>

      <el-col :xs="24" :md="10">
        <div class="kj-card">
          <div class="kj-card-head">
            <span>结构预览</span>
            <span class="kj-muted" style="font-size: 12.5px">
              {{ form.groups.length }} 组 / {{ itemCount }} 项
            </span>
          </div>
          <div class="kj-card-body">
            <el-collapse v-model="activeGroups">
              <el-collapse-item v-for="(g, gi) in form.groups" :key="gi" :name="gi">
                <template #title>
                  <span class="group-title">{{ g.name }}</span>
                  <el-tag size="small" effect="plain" style="margin-left: 8px">{{ g.items.length }} 项</el-tag>
                </template>
                <el-table :data="g.items" size="small" border>
                  <el-table-column prop="name" label="检查项" min-width="150" />
                  <el-table-column prop="note" label="说明" min-width="140" />
                  <el-table-column width="70">
                    <template #default="scope">
                      <el-button text type="danger" size="small" @click="removeItem(gi, scope.$index)">删</el-button>
                    </template>
                  </el-table-column>
                </el-table>
                <div class="add-row">
                  <el-input v-model="newItem[gi]" placeholder="新检查项名称" size="small" style="width: 200px" />
                  <el-button size="small" @click="addItem(gi)">添加</el-button>
                </div>
              </el-collapse-item>
            </el-collapse>
          </div>
        </div>
      </el-col>
    </el-row>

    <div class="footer-bar">
      <el-button @click="$router.push('/package/list')">取消</el-button>
      <el-button type="primary" :loading="saving" @click="onSave">保存套餐</el-button>
    </div>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import * as crud from '@/api/crud'

const route = useRoute()
const router = useRouter()

const isNew = computed(() => route.params.id === 'new')
const loading = ref(false)
const saving = ref(false)
const activeGroups = ref([0])
// 分类从接口取,不再写死:库里没有的分类选中后后端翻译不出 category_id,会存成 null
const categories = ref([])

const form = reactive({
  name: '',
  category: '',
  price: 299,
  originPrice: 399,
  desc: '',
  status: '上线',
  groups: [
    { name: '一般检查', items: [{ name: '身高体重', note: '' }, { name: '血压', note: '' }] },
    { name: '化验检查', items: [{ name: '血常规', note: '23 项' }] },
  ],
})

const newItem = reactive({})
const itemCount = computed(() => form.groups.reduce((s, g) => s + g.items.length, 0))

function addItem(gi) {
  const name = (newItem[gi] || '').trim()
  if (!name) return ElMessage.warning('请输入检查项名称')
  form.groups[gi].items.push({ name, note: '' })
  newItem[gi] = ''
}

function removeItem(gi, ii) {
  form.groups[gi].items.splice(ii, 1)
}

async function onSave() {
  if (!form.name) return ElMessage.warning('请填写套餐名称')
  saving.value = true
  try {
    const payload = {
      ...form,
      groupCount: form.groups.length,
      itemCount: itemCount.value,
    }
    if (isNew.value) await crud.create('package', payload)
    else await crud.update('package', route.params.id, payload)
    ElMessage.success('保存成功,缓存已失效')
    router.push('/package/list')
  } finally {
    saving.value = false
  }
}

onMounted(async () => {
  loading.value = true
  try {
    // 分类下拉
    const cateRes = await crud.list('category', { page: 1, size: 100 })
    categories.value = (cateRes.list || []).map((c) => c.name).filter(Boolean)

    if (isNew.value) {
      form.category = categories.value[0] || ''
      return
    }
    const data = await crud.getOne('package', route.params.id)
    Object.assign(form, data)
    if (!form.groups) {
      form.groups = [{ name: '一般检查', items: [{ name: '身高体重', note: '' }] }]
    }
    // 老数据的分类可能已下线或改名,兜底到第一个可选值,避免下拉显示空白
    if (!categories.value.includes(form.category)) {
      form.category = categories.value[0] || form.category
    }
  } finally {
    loading.value = false
  }
})
</script>

<style scoped>
.group-title { font-weight: 600; }
.add-row { display: flex; gap: 8px; margin-top: 8px; }
.footer-bar {
  position: sticky; bottom: 0; background: #fff; border-top: 1px solid #eef0f3;
  padding: 12px 18px; display: flex; justify-content: flex-end; gap: 10px; margin-top: 14px;
  border-radius: 8px;
}
</style>
