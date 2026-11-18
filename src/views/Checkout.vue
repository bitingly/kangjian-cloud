<template>
  <div class="kj-container">
    <el-page-header content="确认订单" @back="$router.back()" style="margin-bottom: 18px" />

    <el-row :gutter="16">
      <el-col :xs="24" :md="16">
        <!-- 门店 -->
        <div class="kj-card kj-mb">
          <div class="kj-card-head"><span>选择门店</span></div>
          <div class="kj-card-body">
            <el-radio-group v-model="form.storeId">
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
            <span class="kj-muted" style="font-size: 12.5px">满号时段不可选 —— 后端由 Redis 预扣 + 乐观锁保证不超卖</span>
          </div>
          <div class="kj-card-body">
            <div class="field-row">
              <span class="label">日期</span>
              <el-date-picker
                v-model="form.date"
                type="date"
                value-format="YYYY-MM-DD"
                placeholder="选择日期"
                :disabled-date="(d) => d.getTime() < Date.now() - 86400000"
                @change="loadSlots"
              />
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
import { listStores, listSchedules, listCoupons } from '@/api/package'
import { createOrder } from '@/api/order'

const router = useRouter()
const cart = useCartStore()

const stores = ref([])
const coupons = ref([])
const slots = ref([])
const slotLoading = ref(false)
const submitting = ref(false)

const form = reactive({
  storeId: 1,
  date: '',
  slotId: null,
  timeSlot: '',
  couponId: 0,
})

const discount = computed(() => {
  const c = coupons.value.find((x) => x.id === form.couponId)
  if (!c) return 0
  return cart.selectedAmount >= c.threshold ? c.amount : 0
})
const payable = computed(() => Math.max(0, cart.selectedAmount - discount.value))

function pickSlot(s) {
  if (s.booked >= s.capacity) {
    ElMessage.warning('该时段已约满,请换一个')
    return
  }
  form.slotId = s.id
  form.timeSlot = s.timeSlot
}

async function loadSlots() {
  if (!form.date) return
  slotLoading.value = true
  try {
    const pkgId = cart.selectedItems[0]?.packageId || 1
    slots.value = await listSchedules({ packageId: pkgId, date: form.date })
    form.slotId = null
    form.timeSlot = ''
  } finally {
    slotLoading.value = false
  }
}

async function onSubmit() {
  if (!form.date) return ElMessage.warning('请选择预约日期')
  if (!form.slotId) return ElMessage.warning('请选择预约时段')
  if (cart.selectedCount === 0) return ElMessage.warning('购物车没有选中项')

  submitting.value = true
  try {
    const order = await createOrder({
      packageId: cart.selectedItems[0].packageId,
      storeId: form.storeId,
      date: form.date,
      timeSlot: form.timeSlot,
      couponId: form.couponId,
      discount: discount.value,
    })
    ElMessage.success('下单成功,请完成支付')
    router.push(`/pay/${order.orderNo}`)
  } finally {
    submitting.value = false
  }
}

onMounted(async () => {
  if (!cart.items.length) await cart.load()
  stores.value = await listStores()
  coupons.value = await listCoupons()
  const d = new Date(Date.now() + 86400000)
  form.date = d.toISOString().slice(0, 10)
  loadSlots()
})
</script>

<style scoped>
.field-row { display: flex; align-items: flex-start; gap: 14px; margin-bottom: 18px; }
.label { width: 44px; flex: 0 0 auto; color: var(--kj-text-2); font-size: 13px; padding-top: 6px; }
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
