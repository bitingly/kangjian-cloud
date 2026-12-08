<template>
  <div class="kj-container">
    <h1 class="kj-page-title">我的订单</h1>
    <p class="kj-page-sub">订单状态:待支付 → 已支付 → 已预约 / 已完成</p>

    <div class="kj-card">
      <div class="kj-card-head">
        <el-radio-group v-model="status" size="small" @change="load">
          <el-radio-button label="">全部</el-radio-button>
          <el-radio-button label="待支付">待支付</el-radio-button>
          <el-radio-button label="已支付">已支付</el-radio-button>
          <el-radio-button label="已预约">已预约</el-radio-button>
          <el-radio-button label="已完成">已完成</el-radio-button>
        </el-radio-group>
        <el-button text type="primary" @click="$router.push('/packages')">继续选购</el-button>
      </div>

      <div v-loading="loading">
        <el-table v-if="list.length" :data="list">
          <el-table-column prop="orderNo" label="订单号" width="190">
            <template #default="{ row }">
              <router-link :to="`/orders/${row.orderNo}`" class="kj-mono">{{ row.orderNo }}</router-link>
            </template>
          </el-table-column>
          <el-table-column label="套餐" min-width="200">
            <template #default="{ row }">
              <span v-for="p in row.packageList" :key="p.name">{{ p.name }}(×{{ p.quantity }})</span>
            </template>
          </el-table-column>
          <el-table-column label="金额" width="120">
            <template #default="{ row }">
              <span class="kj-price" style="font-size: 15px">¥{{ row.amount }}</span>
            </template>
          </el-table-column>
          <el-table-column label="状态" width="110">
            <template #default="{ row }">
              <el-tag :type="statusType(row.status)" effect="light">{{ row.status }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="createTime" label="下单时间" width="170" />
          <el-table-column label="操作" width="300" fixed="right">
            <template #default="{ row }">
              <div class="row-ops">
                <!-- 主操作:待支付→去支付;已支付/已预约→去约号;已预约→查看预约 -->
                <el-button v-if="row.status === '待支付'" type="primary" size="small" @click="$router.push(`/pay/${row.orderNo}`)">去支付</el-button>
                <el-button v-else-if="row.status === '已支付' || row.status === '已预约'" type="success" size="small" @click="onAppoint(row)">去约号</el-button>
                <el-button v-if="row.status === '已预约'" type="success" plain size="small" @click="$router.push('/appointments')">查看预约</el-button>
                <el-button v-if="!['待支付', '已支付', '已预约'].includes(row.status)" type="primary" plain size="small" @click="$router.push(`/orders/${row.orderNo}`)">详情</el-button>

                <!-- 次操作:取消 -->
                <el-button
                  v-if="['待支付', '已支付', '已预约'].includes(row.status)"
                  text
                  type="danger"
                  size="small"
                  @click="onCancelOrder(row)"
                >取消</el-button>
              </div>
            </template>
          </el-table-column>
        </el-table>
        <el-empty v-else description="还没有订单" class="kj-empty" />
      </div>
    </div>

    <!-- 约号弹窗 -->
    <el-dialog v-model="dlg.visible" title="约号" width="520px">
      <el-form label-width="80px">
        <!-- 一单多套餐时每条明细要各自约一次(一条明细 = 一个人次)。
             以前写死 packageList[0],第二个套餐永远约不上,钱却已经付了。 -->
        <el-form-item v-if="dlg.items.length > 1" label="体检项目">
          <el-select v-model="dlg.orderItemId" placeholder="选择要预约的项目" style="width: 100%" @change="loadSlots">
            <el-option
              v-for="it in dlg.items"
              :key="it.orderItemId"
              :label="`${it.name}(×${it.quantity})`"
              :value="it.orderItemId"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="体检人">
          <el-input v-model="dlg.memberName" placeholder="体检人真实姓名" maxlength="50" />
        </el-form-item>
        <el-form-item label="手机号">
          <el-input v-model="dlg.phone" placeholder="体检人手机号" maxlength="11" />
        </el-form-item>
        <el-form-item label="日期">
          <el-date-picker v-model="dlg.date" type="date" value-format="YYYY-MM-DD" @change="loadSlots" />
        </el-form-item>
        <el-form-item label="时段">
          <el-select v-model="dlg.slot" placeholder="选择时段" style="width: 100%">
            <el-option
              v-for="s in slots"
              :key="s.id"
              :label="`${s.timeSlot}(剩余 ${s.capacity - s.booked})`"
              :value="s.timeSlot"
              :disabled="s.booked >= s.capacity"
            />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dlg.visible = false">取消</el-button>
        <el-button type="primary" :loading="dlg.loading" @click="doAppoint">确认约号</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox, ElNotification } from 'element-plus'
import { listOrders, cancelOrder } from '@/api/order'
import { listSchedules } from '@/api/package'
import { createAppointment } from '@/api/appointment'
import { statusType } from '@/utils/format'

const router = useRouter()
const loading = ref(false)
const list = ref([])
const status = ref('')

const slots = ref([])
const dlg = reactive({
  visible: false, loading: false, order: null, items: [],
  orderItemId: null, date: '', slot: '', memberName: '', phone: '',
})

async function load() {
  loading.value = true
  try {
    const res = await listOrders({ status: status.value })
    list.value = res.list || []
  } finally {
    loading.value = false
  }
}

function onAppoint(row) {
  dlg.order = row
  dlg.items = row.packageList || []
  // 默认选第一条明细;多套餐时用户可在弹窗里改
  dlg.orderItemId = dlg.items[0]?.orderItemId ?? null
  dlg.date = row.appointmentDate || new Date(Date.now() + 86400000).toISOString().slice(0, 10)
  dlg.slot = ''
  dlg.memberName = ''
  dlg.phone = ''
  dlg.visible = true
  loadSlots()
}

async function loadSlots() {
  if (!dlg.date) return
  // 用【这次要约的那条明细的】套餐和门店查号源。
  //   写死 packageList[0] 的后果:买的是套餐 B 也去查套餐 A 的号源 → 约号时后端查不到 → 报"该日期时段不可预约"
  const item = dlg.items.find((i) => i.orderItemId === dlg.orderItemId)
  if (!item?.packageId) {
    ElMessage.warning('订单里没有体检项目')
    return
  }
  slots.value = await listSchedules({
    packageId: item.packageId,
    storeId: dlg.order.storeId,
    date: dlg.date,
  })
  dlg.slot = ''
}

async function doAppoint() {
  if (!dlg.slot) return ElMessage.warning('请选择时段')
  dlg.loading = true
  try {
    // 姓名和手机号必填(门店核验/联系),身份证不再收集
    if (!dlg.memberName?.trim()) return ElMessage.warning('请填写体检人姓名')
    if (!/^1[3-9]\d{9}$/.test(dlg.phone?.trim() || '')) return ElMessage.warning('手机号格式不正确')

    const appt = await createAppointment({
      orderNo: dlg.order.orderNo,
      // 多套餐订单必须指明约哪条明细;后端会校验它属于本订单
      orderItemId: dlg.orderItemId,
      date: dlg.date,
      timeSlot: dlg.slot,
      memberName: dlg.memberName.trim(),
      phone: dlg.phone.trim(),
    })
    dlg.visible = false
    ElNotification.success({
      title: '约号成功',
      message: `签到码:${appt.checkinCode},请按预约时间到店`,
      duration: 5000,
    })
    load()
    router.push('/appointments')
  } finally {
    dlg.loading = false
  }
}


async function onCancelOrder(row) {
  try {
    await ElMessageBox.confirm('取消后不可恢复' + (row.status === '已支付' ? ',已支付金额将退回' : '') + ',确认取消?', '取消订单', { type: 'warning' })
  } catch {
    return
  }
  const res = await cancelOrder(row.orderNo, '用户主动取消')
  // request.js 约定:业务失败不 reject,而是返回 [] —— 失败不能提示"已取消"
  //   (后端成功时 R<Void> 的 data 是 null,失败才是 [])
  if (Array.isArray(res)) {
    ElMessage.error('取消失败,订单状态未变更,请刷新后重试')
    load()
    return
  }
  ElMessage.success('订单已取消')
  load()
}

onMounted(load)
</script>
<style scoped>
.row-ops { display: flex; align-items: center; gap: 6px; flex-wrap: nowrap; }
.row-ops .el-button + .el-button { margin-left: 0; }
.row-ops .el-button { padding: 6px 10px; }
</style>
