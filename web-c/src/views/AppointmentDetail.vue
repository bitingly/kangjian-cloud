<template>
  <div v-loading="loading" class="kj-container">
    <el-page-header content="预约详情" @back="$router.back()" style="margin-bottom: 18px" />

    <template v-if="appt">
      <el-row :gutter="16">
        <el-col :xs="24" :md="14">
          <div class="kj-card kj-mb">
            <div class="kj-card-head">
              <span>预约信息</span>
              <!-- ★ 后端 AppointmentVO:status 是数字码(0待体检/1已完成/2已取消/3已改约),statusText 才是中文 -->
              <el-tag :type="statusType(appt.statusText)" effect="light">{{ appt.statusText }}</el-tag>
            </div>
            <div class="kj-card-body">
              <el-descriptions :column="1" border>
                <el-descriptions-item label="体检套餐">{{ appt.packageName }}</el-descriptions-item>
                <el-descriptions-item label="体检人">{{ appt.memberName }}</el-descriptions-item>
                <!-- ★ P1-6:实名制补上身份证(后端只返回脱敏值,110********1234) -->
                <el-descriptions-item label="身份证">{{ appt.memberIdCard || '—' }}</el-descriptions-item>
                <el-descriptions-item label="门店">{{ appt.storeName }}</el-descriptions-item>
                <el-descriptions-item label="预约时间">{{ appt.examDate }} {{ appt.timeSlot }}</el-descriptions-item>
                <el-descriptions-item label="订单号">
                  <span class="kj-mono">{{ appt.orderNo }}</span>
                </el-descriptions-item>
              </el-descriptions>
            </div>
          </div>

          <!-- 改约 -->
          <div class="kj-card">
            <div class="kj-card-head">
              <span>改约 / 取消</span>
              <el-tooltip content="改约 = 退旧号 + 抢新号,两个动作在同一个事务边界内完成">
                <el-icon><QuestionFilled /></el-icon>
              </el-tooltip>
            </div>
            <div class="kj-card-body">
              <el-form label-width="80px">
                <el-form-item label="新日期">
                  <el-date-picker v-model="form.date" type="date" value-format="YYYY-MM-DD" @change="loadSlots" />
                </el-form-item>
                <el-form-item label="新时段">
                  <el-select v-model="form.slot" placeholder="选择时段" style="width: 260px">
                    <el-option
                      v-for="s in slots"
                      :key="s.id"
                      :label="`${s.timeSlot}(剩余 ${s.capacity - s.booked})`"
                      :value="s.timeSlot"
                      :disabled="s.booked >= s.capacity"
                    />
                  </el-select>
                </el-form-item>
                <el-form-item>
                  <el-button type="primary" :loading="saving" @click="onChange">确认改约</el-button>
                  <el-button type="danger" plain @click="onCancel">取消预约</el-button>
                </el-form-item>
              </el-form>
            </div>
          </div>
        </el-col>

        <el-col :xs="24" :md="10">
          <div class="kj-card code-card">
            <div class="kj-card-head"><span>到店签到码</span></div>
            <div class="kj-card-body">
              <div class="big-code">{{ appt.checkinCode }}</div>
              <p class="kj-muted" style="text-align: center">
                请提前 10 分钟到店,向前台出示此码
              </p>
              <el-alert
                type="info"
                :closable="false"
                show-icon
                title="前台扫码/输入手机号核销后,系统自动排队叫号"
              />
            </div>
          </div>
        </el-col>
      </el-row>
    </template>
  </div>
</template>

<script setup>
import { ref, reactive, onMounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { QuestionFilled } from '@element-plus/icons-vue'
import { getAppointment, rescheduleAppointment, cancelAppointment } from '@/api/appointment'
import { listSchedules } from '@/api/package'
import { cancelOrder } from '@/api/order'
import { statusType } from '@/utils/format'

const route = useRoute()
const router = useRouter()

const loading = ref(false)
const saving = ref(false)
const appt = ref(null)
const slots = ref([])
const form = reactive({ date: '', slot: '' })

async function load() {
  loading.value = true
  try {
    appt.value = await getAppointment(route.params.id)
    form.date = appt.value.examDate
    form.slot = appt.value.timeSlot
    loadSlots()
  } finally {
    loading.value = false
  }
}

async function loadSlots() {
  if (!form.date || !appt.value?.packageId) return
  // ★ 用这条预约自己的套餐和门店查号源(写死 packageId=1 会查到别人的时段)
  slots.value = await listSchedules({
    packageId: appt.value.packageId,
    storeId: appt.value.storeId,
    date: form.date,
  })
}

async function onChange() {
  if (!form.slot) return ElMessage.warning('请选择新时段')
  saving.value = true
  try {
    // 后端会:先扣新号 → 还旧号 → 改预约单(任一步失败整单回滚)
    await rescheduleAppointment(route.params.id, { date: form.date, timeSlot: form.slot })
    ElMessage.success('改约成功')
    await load()
  } finally {
    saving.value = false
  }
}

async function onCancel() {
  await ElMessageBox.confirm(
    '取消预约后号源会释放,但您的【订单仍然保留】(钱已付不会退)。\n\n之后可以在「我的订单」里重新预约,或者申请退款。',
    '取消这次预约?',
    { type: 'warning', confirmButtonText: '取消预约', cancelButtonText: '再想想' }
  )
  // ★ 取消的是「预约」不是「订单」:订单回到"已支付待约号",用户可以重新约或去退款
  await cancelAppointment(route.params.id, '用户取消预约')
  ElMessage.success('预约已取消,订单仍保留,可重新预约或申请退款')
  setTimeout(() => router.push('/appointments'), 800)
}

onMounted(load)
</script>

<style scoped>
.code-card { position: sticky; top: 80px; }
.big-code {
  font-size: 44px; font-weight: 700; letter-spacing: 6px; text-align: center;
  color: var(--el-color-primary); font-family: ui-monospace, Consolas, monospace;
  padding: 14px 0;
}
</style>
