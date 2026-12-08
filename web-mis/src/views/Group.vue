<template>
  <div>
    <h1 class="kj-page-title">检查组 / 检查项</h1>
    <p class="kj-page-sub">
      检查结构字典,对应 pms_group / pms_item。套餐<b>只能引用</b>这里的检查组,不能改组内容;
      套餐与组的差异用「项级例外」表达。
    </p>

    <el-row :gutter="16">
      <!-- ==================== 左:检查组 ==================== -->
      <el-col :span="9">
        <div class="kj-card">
          <div class="kj-card-head">
            <span>检查组</span>
            <el-button v-if="canWriteGroup" type="primary" size="small" @click="openGroupDlg()">
              新建检查组
            </el-button>
          </div>
          <div class="kj-card-body">
            <el-input
              v-model="groupKeyword"
              placeholder="搜索组名称 / 编码"
              clearable
              size="small"
              style="margin-bottom: 10px"
              @keyup.enter="loadGroups"
              @clear="loadGroups"
            />

            <el-table
              v-loading="groupLoading"
              :data="groups"
              size="small"
              highlight-current-row
              :row-class-name="groupRowClass"
              @row-click="selectGroup"
            >
              <el-table-column prop="name" label="组名称" min-width="120" />
              <el-table-column prop="code" label="编码" min-width="110" />
              <el-table-column prop="itemCount" label="项数" width="60" align="center" />
              <el-table-column prop="packageCount" label="套餐" width="60" align="center" />
              <el-table-column prop="status" label="状态" width="76" align="center">
                <template #default="{ row }">
                  <el-tag :type="row.status === '启用' ? 'success' : 'info'" size="small" effect="plain">
                    {{ row.status }}
                  </el-tag>
                </template>
              </el-table-column>
              <el-table-column v-if="canWriteGroup" label="操作" width="110" align="center">
                <template #default="{ row }">
                  <el-button link type="primary" size="small" @click.stop="openGroupDlg(row)">编辑</el-button>
                  <el-button link type="danger" size="small" @click.stop="removeGroup(row)">删除</el-button>
                </template>
              </el-table-column>
            </el-table>

            <el-empty
              v-if="!groupLoading && groups.length === 0"
              description="还没有检查组"
              :image-size="60"
            />
          </div>
        </div>
      </el-col>

      <!-- ==================== 右:组内检查项 ==================== -->
      <el-col :span="15">
        <div class="kj-card">
          <div class="kj-card-head">
            <span>
              检查项
              <el-tag v-if="currentGroup" size="small" style="margin-left: 8px">{{ currentGroup.name }}</el-tag>
            </span>
            <el-button
              v-if="canWriteItem && currentGroup"
              type="primary"
              size="small"
              @click="openItemDlg()"
            >
              新建检查项
            </el-button>
          </div>
          <div class="kj-card-body">
            <el-alert
              v-if="!currentGroup"
              type="info"
              :closable="false"
              title="请在左侧选择一个检查组"
              description="检查项必须属于某个检查组。选中组后可在此维护它的检查项。"
            />

            <template v-else>
              <el-table v-loading="itemLoading" :data="items" size="small">
                <el-table-column prop="name" label="项名称" min-width="130" />
                <el-table-column prop="code" label="编码" min-width="100" />
                <el-table-column prop="unit" label="单位" width="80" />
                <el-table-column prop="refRange" label="参考范围" min-width="110" />
                <el-table-column prop="resultType" label="类型" width="80" align="center">
                  <template #default="{ row }">{{ resultTypeText(row.resultType) }}</template>
                </el-table-column>
                <el-table-column prop="price" label="单价" width="80" align="right">
                  <template #default="{ row }">{{ money(row.price) }}</template>
                </el-table-column>
                <el-table-column prop="status" label="状态" width="76" align="center">
                  <template #default="{ row }">
                    <el-tag :type="row.status === '启用' ? 'success' : 'info'" size="small" effect="plain">
                      {{ row.status }}
                    </el-tag>
                  </template>
                </el-table-column>
                <el-table-column v-if="canWriteItem" label="操作" width="110" align="center">
                  <template #default="{ row }">
                    <el-button link type="primary" size="small" @click="openItemDlg(row)">编辑</el-button>
                    <el-button link type="danger" size="small" @click="removeItem(row)">删除</el-button>
                  </template>
                </el-table-column>
              </el-table>

              <el-empty
                v-if="!itemLoading && items.length === 0"
                description="该检查组下还没有检查项"
                :image-size="60"
              />
            </template>
          </div>
        </div>
      </el-col>
    </el-row>

    <!-- ==================== 检查组弹窗 ==================== -->
    <el-dialog
      v-model="groupDlg.visible"
      :title="groupDlg.mode === 'create' ? '新建检查组' : '编辑检查组'"
      width="460px"
    >
      <el-form :model="groupDlg.form" label-width="90px">
        <el-form-item label="组名称" required>
          <el-input v-model="groupDlg.form.name" maxlength="50" show-word-limit placeholder="如:一般检查" />
        </el-form-item>
        <el-form-item label="编码" required>
          <el-input
            v-model="groupDlg.form.code"
            maxlength="50"
            placeholder="如:GENERAL(唯一,建议大写)"
          />
          <div class="kj-muted" style="font-size: 12px; margin-top: 4px">
            唯一键,保存时自动转大写。不能用 PKG 开头(该前缀保留给历史专属组)。
          </div>
        </el-form-item>
        <el-form-item label="排序">
          <el-input-number v-model="groupDlg.form.sort" :min="0" :max="9999" />
          <span class="kj-muted" style="margin-left: 8px; font-size: 12px">越小越靠前</span>
        </el-form-item>
        <el-form-item label="状态">
          <el-radio-group v-model="groupDlg.form.status">
            <el-radio value="启用">启用</el-radio>
            <el-radio value="停用">停用</el-radio>
          </el-radio-group>
          <div class="kj-muted" style="font-size: 12px; margin-top: 4px">
            停用后 C 端不再展示该组,但套餐的引用关系保留。
          </div>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="groupDlg.visible = false">取消</el-button>
        <el-button type="primary" :loading="groupDlg.loading" @click="submitGroup">保存</el-button>
      </template>
    </el-dialog>

    <!-- ==================== 检查项弹窗 ==================== -->
    <el-dialog
      v-model="itemDlg.visible"
      :title="itemDlg.mode === 'create' ? '新建检查项' : '编辑检查项'"
      width="520px"
    >
      <el-form :model="itemDlg.form" label-width="90px">
        <el-form-item label="所属检查组">
          <el-tag>{{ currentGroup?.name }}</el-tag>
          <span class="kj-muted" style="margin-left: 8px; font-size: 12px">检查项创建后不能换组</span>
        </el-form-item>
        <el-form-item label="项名称" required>
          <el-input v-model="itemDlg.form.name" maxlength="100" show-word-limit placeholder="如:血红蛋白" />
        </el-form-item>
        <el-form-item label="编码" required>
          <el-input v-model="itemDlg.form.code" maxlength="50" placeholder="如:HGB(唯一,建议大写)" />
        </el-form-item>
        <el-form-item label="单位">
          <el-input v-model="itemDlg.form.unit" maxlength="20" placeholder="如:g/L" />
        </el-form-item>
        <el-form-item label="参考范围">
          <el-input v-model="itemDlg.form.refRange" maxlength="100" placeholder="如:115-150" />
        </el-form-item>
        <el-form-item label="结果类型">
          <el-select v-model="itemDlg.form.resultType" style="width: 100%">
            <el-option :value="1" label="数值(可判偏高/偏低)" />
            <el-option :value="2" label="阴阳性" />
            <el-option :value="3" label="文本" />
            <el-option :value="4" label="图片" />
          </el-select>
          <div class="kj-muted" style="font-size: 12px; margin-top: 4px">
            报告录入按此类型判定异常,选错会导致异常判定失效。
          </div>
        </el-form-item>
        <el-form-item label="单价">
          <el-input-number v-model="itemDlg.form.price" :min="0" :precision="2" :step="1" />
          <span class="kj-muted" style="margin-left: 8px; font-size: 12px">加项计价用</span>
        </el-form-item>
        <el-form-item label="排序">
          <el-input-number v-model="itemDlg.form.sort" :min="0" :max="9999" />
        </el-form-item>
        <el-form-item label="状态">
          <el-radio-group v-model="itemDlg.form.status">
            <el-radio value="启用">启用</el-radio>
            <el-radio value="停用">停用</el-radio>
          </el-radio-group>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="itemDlg.visible = false">取消</el-button>
        <el-button type="primary" :loading="itemDlg.loading" @click="submitItem">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
/**
 * 检查组 / 检查项字典页。
 *
 * 取消「专属组」后,组与项成为纯字典,只能在这里维护 —— 套餐编辑页只读引用。
 * 本页是主从结构(左组右项),CrudTable 是单表组件,所以独立实现。
 *
 * 权限:按钮显隐按 admin:group:write / admin:item:write;真正的拦截在服务端
 * PermissionInterceptor,手动构造请求照样 403。
 */
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import * as crud from '@/api/crud'
import { money } from '@/utils/format'
import { useUserStore } from '@/store/user'

const user = useUserStore()
const canWriteGroup = computed(() => user.hasPerm('admin:group:write'))
const canWriteItem = computed(() => user.hasPerm('admin:item:write'))

/* ==================== 检查组 ==================== */
const groups = ref([])
const groupLoading = ref(false)
const groupKeyword = ref('')
const currentGroup = ref(null)

async function loadGroups() {
  groupLoading.value = true
  try {
    // 字典总量不大(几十个组),一次拉 200 条不做分页,左侧列表直接全量展示
    const res = await crud.list('group', { page: 1, size: 200, keyword: groupKeyword.value })
    groups.value = res.list || []
    // 选中项若已不存在(被删 / 被搜索过滤掉),回落到第一组
    if (currentGroup.value) {
      const still = groups.value.find((g) => g.id === currentGroup.value.id)
      currentGroup.value = still || null
    }
    if (!currentGroup.value && groups.value.length > 0) {
      selectGroup(groups.value[0])
    } else if (!currentGroup.value) {
      items.value = []
    }
  } finally {
    groupLoading.value = false
  }
}

function selectGroup(row) {
  currentGroup.value = row
  loadItems()
}

function groupRowClass({ row }) {
  return currentGroup.value && row.id === currentGroup.value.id ? 'kj-row-active' : ''
}

const groupDlg = reactive({
  visible: false,
  mode: 'create',
  loading: false,
  id: null,
  form: { name: '', code: '', sort: 0, status: '启用' },
})

function openGroupDlg(row) {
  groupDlg.mode = row ? 'edit' : 'create'
  groupDlg.id = row ? row.id : null
  groupDlg.form = row
    ? { name: row.name, code: row.code, sort: row.sort ?? 0, status: row.status || '启用' }
    : { name: '', code: '', sort: 0, status: '启用' }
  groupDlg.visible = true
}

async function submitGroup() {
  if (!groupDlg.form.name.trim()) return ElMessage.warning('请填写检查组名称')
  if (!groupDlg.form.code.trim()) return ElMessage.warning('请填写检查组编码')
  groupDlg.loading = true
  try {
    if (groupDlg.mode === 'create') {
      await crud.create('group', { ...groupDlg.form })
      ElMessage.success('检查组已创建')
    } else {
      await crud.update('group', groupDlg.id, { ...groupDlg.form })
      ElMessage.success('检查组已更新')
    }
    groupDlg.visible = false
    await loadGroups()
  } finally {
    groupDlg.loading = false
  }
}

async function removeGroup(row) {
  // 删除是级联的:组内检查项会一起没,所以弹窗必须把「连带删掉几项」说清楚,
  // 不能只说「确定删除」。被套餐引用 / 被登记为加项时服务端仍会拒绝,那里同样要提示。
  const itemCount = row.itemCount ?? 0
  const extra = itemCount > 0 ? `组内 ${itemCount} 个检查项会一并删除。` : '该组下没有检查项。'
  await ElMessageBox.confirm(
    `确定删除检查组「${row.name}」?${extra}若它仍被套餐引用、或组内项被别的套餐登记为「加项」,服务端会拒绝删除。`,
    '删除检查组',
    { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' },
  )
  await crud.remove('group', row.id)
  ElMessage.success(itemCount > 0 ? `已删除检查组及其 ${itemCount} 个检查项` : '已删除')
  if (currentGroup.value && currentGroup.value.id === row.id) {
    currentGroup.value = null
  }
  await loadGroups()
}

/* ==================== 检查项 ==================== */
const items = ref([])
const itemLoading = ref(false)

async function loadItems() {
  if (!currentGroup.value) {
    items.value = []
    return
  }
  itemLoading.value = true
  try {
    const res = await crud.list('item', { page: 1, size: 200, groupId: currentGroup.value.id })
    items.value = res.list || []
  } finally {
    itemLoading.value = false
  }
}

const itemDlg = reactive({
  visible: false,
  mode: 'create',
  loading: false,
  id: null,
  form: {
    name: '',
    code: '',
    unit: '',
    refRange: '',
    resultType: 1,
    price: 0,
    sort: 0,
    status: '启用',
  },
})

function openItemDlg(row) {
  itemDlg.mode = row ? 'edit' : 'create'
  itemDlg.id = row ? row.id : null
  itemDlg.form = row
    ? {
        name: row.name,
        code: row.code,
        unit: row.unit || '',
        refRange: row.refRange || '',
        resultType: row.resultType ?? 1,
        price: Number(row.price ?? 0),
        sort: row.sort ?? 0,
        status: row.status || '启用',
      }
    : { name: '', code: '', unit: '', refRange: '', resultType: 1, price: 0, sort: 0, status: '启用' }
  itemDlg.visible = true
}

async function submitItem() {
  if (!currentGroup.value) return ElMessage.warning('请先选择检查组')
  if (!itemDlg.form.name.trim()) return ElMessage.warning('请填写检查项名称')
  if (!itemDlg.form.code.trim()) return ElMessage.warning('请填写检查项编码')
  itemDlg.loading = true
  try {
    if (itemDlg.mode === 'create') {
      // groupId 只在新增时传:后端刻意不支持改组(改组等于搬运,是另一个操作)
      await crud.create('item', { ...itemDlg.form, groupId: currentGroup.value.id })
      ElMessage.success('检查项已创建')
    } else {
      await crud.update('item', itemDlg.id, { ...itemDlg.form })
      ElMessage.success('检查项已更新')
    }
    itemDlg.visible = false
    await loadItems()
    await loadGroups()   // 左侧的「项数」要跟着变
  } finally {
    itemDlg.loading = false
  }
}

async function removeItem(row) {
  await ElMessageBox.confirm(
    `确定删除检查项「${row.name}」?若它被某个套餐登记为例外(排除/加项),服务端会拒绝删除。`,
    '删除检查项',
    { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' },
  )
  await crud.remove('item', row.id)
  ElMessage.success('已删除')
  await loadItems()
  await loadGroups()
}

/* ==================== 展示 ==================== */
const RESULT_TYPE_TEXT = { 1: '数值', 2: '阴阳性', 3: '文本', 4: '图片' }
function resultTypeText(t) {
  return RESULT_TYPE_TEXT[t] ?? t ?? '—'
}

onMounted(loadGroups)
</script>

<style scoped>
:deep(.kj-row-active) {
  background-color: var(--el-color-primary-light-9);
}
</style>
