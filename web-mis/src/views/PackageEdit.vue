<template>
  <div v-loading="loading" class="kj-container">
    <el-page-header :content="isNew ? '新建套餐' : '编辑套餐'" @back="$router.push('/package/list')" style="margin-bottom: 16px" />

    <el-row :gutter="14">
      <el-col :xs="24" :md="11">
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

      <el-col :xs="24" :md="13">
        <div class="kj-card">
          <div class="kj-card-head">
            <span>结构预览</span>
            <div class="head-actions">
              <span class="kj-muted" style="font-size: 12.5px">
                {{ form.groups.length }} 组 / {{ itemCount }} 项
              </span>
              <el-button size="small" type="primary" plain @click="openGroupPicker">+ 添加检查组</el-button>
            </div>
          </div>
          <div class="kj-card-body">
            <el-collapse v-model="activeGroups">
              <el-collapse-item v-for="(g, gi) in form.groups" :key="gi" :name="gi">
                <template #title>
                  <span class="group-title">{{ g.name }}</span>
                  <el-tag size="small" effect="plain" style="margin-left: 8px">{{ g.items.length }} 项</el-tag>
                  <el-tag v-if="g.owned === false" size="small" type="warning" effect="plain" style="margin-left: 6px">共享组 · 只读</el-tag>
                </template>
                <div v-if="g.owned === false" class="kj-muted" style="font-size: 12.5px; margin-bottom: 6px">
                  共享检查组:所有引用它的套餐共用同一份内容。要改内容请到「检查组」管理,或删掉本组改用专属组。
                </div>
                <div class="group-bar">
                  <span class="kj-muted" style="font-size: 12.5px">组名</span>
                  <el-input v-model="g.name" size="small" placeholder="检查组名称" style="width: 180px" :disabled="g.owned === false" />
                  <el-button text type="danger" size="small" @click="removeGroup(gi)">删除本组</el-button>
                </div>
                <el-table :data="g.items" size="small" border>
                  <el-table-column label="检查项" min-width="130">
                    <template #default="{ row }"><el-input v-model="row.name" size="small" :disabled="g.owned === false" /></template>
                  </el-table-column>
                  <el-table-column label="单位" width="85">
                    <template #default="{ row }"><el-input v-model="row.unit" size="small" placeholder="g/L" :disabled="g.owned === false" /></template>
                  </el-table-column>
                  <el-table-column label="参考范围" min-width="120">
                    <template #default="{ row }"><el-input v-model="row.refRange" size="small" placeholder="115-150" :disabled="g.owned === false" /></template>
                  </el-table-column>
                  <el-table-column label="类型" width="100">
                    <template #default="{ row }">
                      <el-select v-model="row.resultType" size="small" :disabled="g.owned === false">
                        <el-option :value="1" label="数值" />
                        <el-option :value="2" label="阴阳性" />
                        <el-option :value="3" label="文本" />
                        <el-option :value="4" label="图片" />
                      </el-select>
                    </template>
                  </el-table-column>
                  <el-table-column v-if="g.owned !== false" width="60">
                    <template #default="scope">
                      <el-button text type="danger" size="small" @click="removeItem(gi, scope.$index)">删</el-button>
                    </template>
                  </el-table-column>
                </el-table>
                <div v-if="g.owned !== false" class="add-row">
                  <el-select
                    v-model="picked[gi]"
                    multiple
                    filterable
                    collapse-tags
                    collapse-tags-tooltip
                    placeholder="从检查项库选择，可多选"
                    size="small"
                    style="flex: 1; min-width: 200px"
                  >
                    <el-option-group v-for="grp in libraryGroups" :key="grp.name" :label="grp.name">
                      <el-option
                        v-for="it in grp.items"
                        :key="it.itemId"
                        :label="itemLabel(it)"
                        :value="it.itemId"
                      />
                    </el-option-group>
                  </el-select>
                  <el-button size="small" type="primary" @click="addPicked(gi)">加入本组</el-button>
                </div>
                <div v-if="g.owned !== false" class="add-row">
                  <el-input v-model="newItem[gi]" placeholder="或手填检查项名称" size="small" style="width: 180px" />
                  <el-button size="small" @click="addItem(gi)">添加</el-button>
                </div>
              </el-collapse-item>
            </el-collapse>
          </div>
        </div>
      </el-col>
    </el-row>

    <el-dialog v-model="groupPicker" title="添加检查组" width="560px" append-to-body>
      <div class="picker-tip">从公共检查组复制，组内检查项会连同单位、参考范围一起带入</div>
      <div v-if="!libraryGroups.length" class="picker-empty">没有可选的公共检查组</div>
      <div
        v-for="grp in libraryGroups"
        :key="grp.name"
        class="picker-item"
        :class="{ on: groupPick.includes(grp.name), off: groupExists(grp.name) }"
        @click="toggleGroupPick(grp.name)"
      >
        <el-checkbox
          :model-value="groupPick.includes(grp.name)"
          :disabled="groupExists(grp.name)"
          @click.stop
        />
        <div class="picker-main">
          <div class="picker-name">
            {{ grp.name }}
            <span class="picker-count">{{ grp.items.length }} 项</span>
            <el-tag v-if="groupExists(grp.name)" size="small" type="info" effect="plain">已存在</el-tag>
          </div>
          <div class="picker-preview">{{ grp.items.map((x) => x.itemName).join('、') }}</div>
        </div>
      </div>
      <template #footer>
        <el-button @click="groupPicker = false">取消</el-button>
        <el-button @click="addEmptyGroup">新建空组</el-button>
        <el-button type="primary" :disabled="!groupPick.length" @click="addPickedGroups">
          添加所选{{ groupPick.length ? ` (${groupPick.length})` : '' }}
        </el-button>
      </template>
    </el-dialog>

    <div class="footer-bar">
      <el-button @click="$router.push('/package/list')">取消</el-button>
      <el-button type="primary" :loading="saving" @click="onSave">保存套餐</el-button>
    </div>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import * as crud from '@/api/crud'
import { request } from '@/utils/request'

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
    {
      name: '一般检查',
      items: [
        { name: '身高体重', unit: 'cm', refRange: '—', resultType: 1 },
        { name: '血压', unit: 'mmHg', refRange: '90-140/60-90', resultType: 1 },
      ],
    },
    {
      name: '化验检查',
      items: [{ name: '血常规', unit: '', refRange: '4.0-10.0', resultType: 1 }],
    },
  ],
})

const newItem = reactive({})
const itemCount = computed(() => form.groups.reduce((s, g) => s + g.items.length, 0))

// 可复用的检查项库：公共检查组下的项，加进套餐时一并带出单位 / 参考范围 / 类型
const libraryItems = ref([])
const picked = reactive({})

const libraryGroups = computed(() => {
  const map = new Map()
  for (const it of libraryItems.value) {
    const name = it.groupName || '未分组'
    if (!map.has(name)) map.set(name, [])
    map.get(name).push(it)
  }
  return [...map.entries()].map(([name, items]) => ({ name, items }))
})

function itemLabel(it) {
  const parts = [it.itemName]
  if (it.unit) parts.push(it.unit)
  if (it.refRange) parts.push(it.refRange)
  return parts.join(' · ')
}

// 添加检查组：优先从公共组复制，也允许新建空组
const groupPicker = ref(false)
const groupPick = ref([])

function groupExists(name) {
  return form.groups.some((g) => g.name === name)
}

function openGroupPicker() {
  groupPick.value = []
  groupPicker.value = true
}

function toggleGroupPick(name) {
  if (groupExists(name)) return
  const i = groupPick.value.indexOf(name)
  if (i >= 0) groupPick.value.splice(i, 1)
  else groupPick.value.push(name)
}

function addPickedGroups() {
  let added = 0
  for (const name of groupPick.value) {
    const lg = libraryGroups.value.find((x) => x.name === name)
    if (!lg) continue
    form.groups.push({
      name,
      items: lg.items.map((it) => ({
        name: it.itemName,
        unit: it.unit || '',
        refRange: it.refRange || '',
        resultType: it.resultType || 1,
      })),
    })
    added++
  }
  groupPicker.value = false
  groupPick.value = []
  if (added) {
    activeGroups.value = [form.groups.length - 1]
    ElMessage.success(`已添加 ${added} 个检查组`)
  }
}

async function addEmptyGroup() {
  try {
    const { value } = await ElMessageBox.prompt('请输入检查组名称', '新建空组', {
      confirmButtonText: '添加',
      cancelButtonText: '取消',
      inputPattern: /^\S.{0,49}$/,
      inputErrorMessage: '名称 1-50 个字，且不能以空格开头',
    })
    groupPicker.value = false
    form.groups.push({ name: value.trim(), items: [] })
    activeGroups.value = [form.groups.length - 1]
  } catch {
    // 用户取消，不处理
  }
}

function removeGroup(gi) {
  form.groups.splice(gi, 1)
  picked[gi] = []
}

function addPicked(gi) {
  const ids = picked[gi] || []
  if (!ids.length) return ElMessage.warning('请先从检查项库选择')
  const byId = new Map(libraryItems.value.map((it) => [it.itemId, it]))
  const exist = new Set(form.groups[gi].items.map((x) => x.name))
  let added = 0
  for (const id of ids) {
    const it = byId.get(id)
    if (!it || exist.has(it.itemName)) continue
    form.groups[gi].items.push({
      name: it.itemName,
      unit: it.unit || '',
      refRange: it.refRange || '',
      resultType: it.resultType || 1,
    })
    exist.add(it.itemName)
    added++
  }
  picked[gi] = []
  if (added) ElMessage.success(`已加入 ${added} 项`)
  else ElMessage.info('所选项目都已经在这个组里了')
}

function addItem(gi) {
  const name = (newItem[gi] || '').trim()
  if (!name) return ElMessage.warning('请输入检查项名称')
  form.groups[gi].items.push({ name, unit: '', refRange: '', resultType: 1 })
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
    ElMessage.success('保存成功')
    router.push('/package/list')
  } finally {
    saving.value = false
  }
}

onMounted(async () => {
  loading.value = true
  try {
    // 分类下拉 + 检查项库并行取；库取不到不影响主流程，只是没法「从库里选」
    const [cateRes, lib] = await Promise.all([
      crud.list('category', { page: 1, size: 100 }),
      request({ url: '/admin/package/items/library' }).catch(() => []),
    ])
    categories.value = (cateRes.list || []).map((c) => c.name).filter(Boolean)
    libraryItems.value = lib || []

    if (isNew.value) {
      form.category = categories.value[0] || ''
      return
    }
    const data = await crud.getOne('package', route.params.id)
    Object.assign(form, data)
    // 详情接口的 status 是 1/0，表单 radio 的取值是「上线」「下线」；不转会导致两个都不选中
    form.status = data.status === 0 ? '下线' : '上线'
    // 管理端详情返回的就是可编辑结构(name / unit / refRange / resultType)，与表单字段一一对应
    // groupId / itemId 必须原样带回：后端按它们做增量 diff，丢了就只能当新组/新项插，
    // 结果是每次保存都重建一堆重复的检查组（历史 bug）。
    form.groups = (data.groups || []).map((g) => ({
      groupId: g.groupId ?? null,
      code: g.code ?? null,
      // 共享组(owned=false)在套餐编辑页只读:内容归共享组自己管,这里改了也会被后端忽略
      owned: g.owned !== false,
      name: g.name,
      items: (g.items || []).map((it) => ({
        itemId: it.itemId ?? null,
        name: it.name || '',
        unit: it.unit || '',
        refRange: it.refRange || '',
        resultType: it.resultType || 1,
      })),
    }))
    if (!form.groups.length) {
      form.groups = [{ name: '一般检查', items: [] }]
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
.head-actions { display: flex; align-items: center; gap: 10px; }
.group-bar { display: flex; align-items: center; gap: 8px; margin-bottom: 8px; }
.add-row { display: flex; gap: 8px; margin-top: 8px; flex-wrap: wrap; }
.picker-tip { font-size: 12.5px; color: #8a94a6; margin-bottom: 10px; }
.picker-empty { padding: 24px 0; text-align: center; color: #b4bcc9; font-size: 13px; }
.picker-item {
  display: flex; gap: 10px; padding: 10px 12px; margin-bottom: 8px;
  border: 1px solid #e8ebf0; border-radius: 8px; cursor: pointer; transition: 0.15s;
}
.picker-item:hover { border-color: #c6d4ff; background: #f7f9ff; }
.picker-item.on { border-color: #3b6ef6; background: #f2f6ff; }
.picker-item.off { cursor: not-allowed; opacity: 0.6; background: #fafbfc; }
.picker-main { flex: 1; min-width: 0; }
.picker-name { font-size: 13.5px; font-weight: 600; display: flex; align-items: center; gap: 8px; }
.picker-count { font-weight: 400; color: #8a94a6; font-size: 12px; }
.picker-preview {
  font-size: 12px; color: #8a94a6; margin-top: 3px;
  overflow: hidden; text-overflow: ellipsis; white-space: nowrap;
}
.footer-bar {
  position: sticky; bottom: 0; background: #fff; border-top: 1px solid #eef0f3;
  padding: 12px 18px; display: flex; justify-content: flex-end; gap: 10px; margin-top: 14px;
  border-radius: 8px;
}
</style>
