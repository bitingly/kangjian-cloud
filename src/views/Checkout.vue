<template>
  <div class="kj-container">
    <el-page-header content="确认订单" @back="$router.back()" style="margin-bottom: 18px" />

    <el-row :gutter="16">
      <el-col :xs="24" :md="16">
        <!-- 门店 -->
        <div class="kj-card kj-mb">
          <div class="kj-card-head"><span>选择门店</span></div>
          <div class="kj-card-body">
            <el-radio-group v-model="form.storeId" @change="onStoreChange">
              <el-radio v-for="s in stores" :key="s.id" :label="s.id" border>
                {{ s.name }} · {{ s.address }}
              </el-radio>
            </el-radio-group>
          </div>
        </div>

        <!-- 日期 + 时段(号源) -->
        <div class="kj-card kj-mb">
          <div class="kj-card-head">
            <span>预约日期与时段</span>
            <span class="kj-muted" style="font-size: 12.5px">已满的日期/时段不可选 —— 下单时由后端校验余量</span>
          </div>
          <div class="kj-card-body">
            <!-- ★ 14 天号源条:一眼看出哪天有号(不用一天天点着试) -->
            <div v-if="Object.keys(dayAvail).length" class="field-row">
              <span class="label">快捷</span>
              <div v-loading="availLoading" class="day-strip">
                <div
                  v-for="d in dayList"
                  :key="d.date"
                  class="day-chip"
                  :class="{ full: !d.available, active: form.date === d.date }"
                  @click="pickDate(d)"
                >
                  <div class="day-week">{{ d.week }}</div>
                  <div class="day-date">{{ d.date.slice(5) }}</div>
                  <div class="day-left">{{ !d.available ? '已满' : (d.remaining == null ? '—' : `余${d.remaining}`) }}</div>
                </div>
                <div v-if="!Object.keys(dayAvail).length" class="kj-muted" style="font-size: 12.5px">
                  {{ availLoading ? '号源加载中…' : '暂无号源信息' }}
                </div>
              </div>
            </div>

            <div class="field-row">
              <span class="label">日期</span>
              <el-date-picker
                v-model="form.date"
                type="date"
                value-format="YYYY-MM-DD"
                placeholder="选择日期"
                :disabled-date="disabledDate"
                @change="loadSlots"
              />
              <span v-if="nearAvailable" class="avail-hint">
                最近可约 <b>{{ nearAvailable.date.slice(5) }}</b> (余 {{ nearAvailable.remaining }} 号)
              </span>
              <span v-else-if="dayList.length && !hasAnyAvailable" class="avail-hint bad">
                未来 {{ DAYS_AHEAD }} 天暂无号源
              </span>
            </div>

            <div v-loading="slotLoading" class="field-row">
              <span class="label">时段</span>
              <div class="slots">
                <div
                  v-for="s in slots"
                  :key="s.id"
                  class="slot"
                  :class="{ full: s.booked >= s.capacity, active: form.slotId === s.id }"
                  @click="pickSlot(s)"
                >
                  <div class="slot-time">{{ s.timeSlot }}</div>
                  <div class="slot-stock">
                    已约 {{ s.booked }} / {{ s.capacity }}
                    <el-tag v-if="s.booked >= s.capacity" size="small" type="danger" effect="plain">已满</el-tag>
                  </div>
                </div>
                <div v-if="!slots.length" class="kj-muted" style="font-size: 12.5px">
                  {{ slotLoading ? '加载中…' : (form.date ? '当天没有可预约时段' : '请先选择日期') }}
                </div>
              </div>
            </div>
          </div>
        </div>

        <!-- 优惠券 -->
        <div class="kj-card">
          <div class="kj-card-head"><span>优惠券</span></div>
          <div class="kj-card-body">
            <el-radio-group v-model="form.couponId">
              <el-radio :label="0" border>不使用</el-radio>
              <el-radio v-for="c in coupons" :key="c.id" :label="c.id" border>
                {{ c.name }}(满 {{ c.threshold }} 减 {{ c.amount }})
              </el-radio>
            </el-radio-group>
          </div>
        </div>
      </el-col>

      <!-- 右侧汇总 -->
      <el-col :xs="24" :md="8">
        <div class="kj-card summary">
          <div class="kj-card-head"><span>订单汇总</span></div>
          <div class="kj-card-body">
            <div class="sum-item" v-for="i in cart.selectedItems" :key="i.id">
              <span>{{ i.name }} × {{ i.quantity }}</span>
              <span>¥{{ i.price * i.quantity }}</span>
            </div>
            <div class="hr" />
            <div class="sum-item">
              <span class="kj-muted">商品合计</span>
              <span>¥{{ cart.selectedAmount }}</span>
            </div>
            <div class="sum-item">
              <span class="kj-muted">优惠</span>
              <span style="color: #dc2626">-¥{{ discount }}</span>
            </div>
            <div class="hr" />
            <div class="sum-item">
              <span>应付</span>
              <span class="kj-price" style="font-size: 22px">¥{{ payable }}</span>
            </div>
            <el-button
              type="primary"
              size="large"
              style="width: 100%; margin-top: 16px"
              :loading="submitting"
              @click="onSubmit"
            >
              提交订单
            </el-button>
          </div>
        </div>
      </el-col>
    </el-row>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useCartStore } from '@/store/cart'
import { listStores, listSchedules, listScheduleDates, listCoupons } from '@/api/package'
import { createOrder } from '@/api/order'

const router = useRouter()
const cart = useCartStore()

/** 号源预览天数(14 天:两周内一般够用户选) */
const DAYS_AHEAD = 14

const stores = ref([])
const coupons = ref([])
const slots = ref([])
const slotLoading = ref(false)
const submitting = ref(false)
/** date -> { date, available, remaining } */
const dayAvail = ref({})
const availLoading = ref(false)

const form = reactive({
  storeId: null,
  date: '',
  slotId: null,
  timeSlot: '',
  couponId: 0,
})

/**
 * ★ 幂等键:进入结算页时生成一次,本次提交(以及用户重复点击)都用同一个。
 *   后端 oms_order 上有 uk_order_idem 唯一索引 —— 同一个 key 不会生成两笔订单。
 *   换个页面/刷新会重新生成,那是新的下单意图,允许新订单。
 */
const idempotentKey = ref('')

function genIdemKey() {
  if (globalThis.crypto?.randomUUID) return globalThis.crypto.randomUUID().replace(/-/g, '')
  return 'k' + Date.now().toString(36) + Math.random().toString(36).slice(2, 12)
}

const discount = computed(() => {
  const c = coupons.value.find((x) => x.id === form.couponId)
  if (!c) return 0
  return cart.selectedAmount >= c.threshold ? c.amount : 0
})
const payable = computed(() => Math.max(0, cart.selectedAmount - discount.value))

/** 未来 14 天(带周几 + 有号情况),用于"快捷"号源条 */
const dayList = computed(() => {
  const WEEK = ['周日', '周一', '周二', '周三', '周四', '周五', '周六']
  const out = []
  for (let i = 0; i < DAYS_AHEAD; i++) {
    const d = new Date()
    d.setHours(0, 0, 0, 0)
    d.setDate(d.getDate() + i)
    const key = ymd(d)
    const info = dayAvail.value[key]
    out.push({
      date: key,
      week: i === 0 ? '今天' : i === 1 ? '明天' : WEEK[d.getDay()],
      available: info ? !!info.available : true,   // 后端没返回信息时不禁用(降级)
      remaining: info ? info.remaining : null,
    })
  }
  return out
})
const hasAnyAvailable = computed(() => dayList.value.some((d) => d.available))
const nearAvailable = computed(() => {
  const list = Object.values(dayAvail.value)
    .filter((r) => r.available)
    .sort((a, b) => (a.date < b.date ? -1 : 1))
  return list[0] || null
})

function ymd(d) {
  const p = (n) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}`
}

/** 日期选择器:过去的日子 + 已满的日子置灰 */
function disabledDate(d) {
  const today = new Date()
  today.setHours(0, 0, 0, 0)
  if (d.getTime() < today.getTime()) return true
  const info = dayAvail.value[ymd(d)]
  return !!info && !info.available
}

function currentPackageId() {
  return cart.selectedItems[0]?.packageId || null
}

/** 拉未来 14 天的号源摘要(依赖门店 + 套餐) */
async function loadAvailability() {
  const pkgId = currentPackageId()
  if (!pkgId || !form.storeId) {
    dayAvail.value = {}
    return
  }
  availLoading.value = true
  try {
    const start = new Date()
    const end = new Date()
    end.setDate(end.getDate() + DAYS_AHEAD - 1)
    const rows = await listScheduleDates({
      packageId: pkgId,
      storeId: form.storeId,
      from: ymd(start),
      to: ymd(end),
    })
    const map = {}
    for (const r of rows || []) map[r.date] = r
    dayAvail.value = map
  } catch (e) {
    // 接口还没实现 / 出错 -> 降级:不禁用任何日期,原有流程照常可用
    console.warn('[checkout] 号源摘要加载失败(后端可能还没实现 /c/schedules/dates):', e?.message || e)
    dayAvail.value = {}
  } finally {
    availLoading.value = false
  }
}

/** 自动选中最近有号的一天;都满了就留在今天 */
async function autoPickDate() {
  const first = nearAvailable.value
  if (first) {
    form.date = first.date
  } else if (!form.date) {
    const d = new Date()
    d.setDate(d.getDate() + 1)
    form.date = ymd(d)
  }
}

async function pickDate(d) {
  if (!d.available) {
    ElMessage.warning('该日期已约满,请选择其它日期')
    return
  }
  form.date = d.date
  form.slotId = null
  form.timeSlot = ''
  await loadSlots()
}

async function onStoreChange() {
  // 换门店 = 换号源,已选时段要清掉
  form.slotId = null
  form.timeSlot = ''
  slots.value = []
  await loadAvailability()
  await autoPickDate()
  await loadSlots()
}

function pickSlot(s) {
  if (s.booked >= s.capacity) {
    ElMessage.warning('该时段已约满,请换一个')
    return
  }
  form.slotId = s.id
  form.timeSlot = s.timeSlot
}

async function loadSlots() {
  form.slotId = null
  form.timeSlot = ''
  const pkgId = currentPackageId()
  if (!form.date || !pkgId) {
    slots.value = []
    return
  }
  slotLoading.value = true
  try {
    slots.value =
      (await listSchedules({ packageId: pkgId, storeId: form.storeId, date: form.date })) || []
  } finally {
    slotLoading.value = false
  }
}

async function onSubmit() {
  if (cart.selectedCount === 0) return ElMessage.warning('购物车没有选中项')
  if (!form.storeId) return ElMessage.warning('请选择门店')
  if (!form.date) return ElMessage.warning('请选择预约日期')
  if (!form.slotId) return ElMessage.warning('请选择预约时段')

  if (!idempotentKey.value) idempotentKey.value = genIdemKey()

  submitting.value = true
  try {
    const order = await createOrder({
      // ★ 商品由后端按购物车勾选项生成,前端只传"用户的选择"
      storeId: form.storeId,
      date: form.date,
      slotId: form.slotId,
      timeSlot: form.timeSlot,
      couponId: form.couponId,
      // ★ 幂等键:同一次结算重复提交只会生成一笔订单
      idempotentKey: idempotentKey.value,
      // ★ 不再传 discount:优惠金额必须由后端按 couponId 自己算(F12 可改,不能信)
    })
    // ★ request.js 约定:业务失败不 reject,而是返回 []。
    //   拿到空数组还继续 success + 跳转 → 会跳到 /pay/undefined 的空白收银台
    if (!order?.orderNo) return
    ElMessage.success('下单成功,请完成支付')
    router.push(`/pay/${order.orderNo}`)
  } finally {
    submitting.value = false
  }
}

onMounted(async () => {
  idempotentKey.value = genIdemKey()
  if (!cart.items.length) await cart.load()

  stores.value = (await listStores()) || []
  form.storeId = stores.value[0]?.id || null
  coupons.value = (await listCoupons()) || []

  await loadAvailability()
  await autoPickDate()
  await loadSlots()
})
</script>

<style scoped>
.field-row { display: flex; align-items: flex-start; gap: 14px; margin-bottom: 18px; flex-wrap: wrap; }
.label { width: 44px; flex: 0 0 auto; color: var(--kj-text-2); font-size: 13px; padding-top: 6px; }
.avail-hint { font-size: 12.5px; color: var(--kj-text-2); padding-top: 6px; }
.avail-hint b { color: var(--el-color-primary); }
.avail-hint.bad { color: #dc2626; }

/* 14 天号源条 */
.day-strip { display: flex; gap: 8px; flex-wrap: wrap; }
.day-chip {
  min-width: 64px; padding: 6px 8px; border: 1px solid var(--kj-line); border-radius: 9px;
  background: #fff; cursor: pointer; text-align: center; line-height: 1.35; transition: all 0.15s;
}
.day-chip:hover { border-color: var(--el-color-primary-light-5); }
.day-chip.active { border-color: var(--el-color-primary); background: var(--el-color-primary-light-9); }
.day-chip.full { opacity: 0.5; cursor: not-allowed; background: #f9fafb; }
.day-week { font-size: 12px; color: var(--kj-text-2); }
.day-date { font-size: 13px; font-weight: 600; }
.day-left { font-size: 11.5px; color: var(--el-color-primary); }
.day-chip.full .day-left { color: #dc2626; }

.slots { display: flex; flex-wrap: wrap; gap: 10px; }
.slot {
  border: 1px solid var(--kj-line); border-radius: 9px; padding: 10px 14px;
  cursor: pointer; transition: all 0.15s; background: #fff; min-width: 150px;
}
.slot:hover { border-color: var(--el-color-primary-light-5); }
.slot.active { border-color: var(--el-color-primary); background: var(--el-color-primary-light-9); }
.slot.full { opacity: 0.55; cursor: not-allowed; background: #f9fafb; }
.slot-time { font-weight: 600; }
.slot-stock { font-size: 12.5px; color: var(--kj-text-2); margin-top: 2px; }
.summary { position: sticky; top: 80px; }
.sum-item { display: flex; justify-content: space-between; padding: 6px 0; font-size: 13.5px; }
.hr { height: 1px; background: var(--kj-line); margin: 10px 0; }
</style>