<template>
  <div class="screen">
    <!-- 顶栏 -->
    <div class="screen-head">
      <div class="screen-title">康检云 · 体检叫号</div>
      <div class="screen-meta">
        <span>{{ now }}</span>
        <span class="dot-live">实时</span>
      </div>
    </div>

    <div class="screen-body">
      <!-- 当前叫号 -->
      <div class="current">
        <div class="current-label">当前叫号</div>
        <div class="current-no">{{ current ? current.seqNo : '—' }}</div>
        <div class="current-name">{{ current ? current.customerName : '暂无叫号' }}</div>
        <div class="current-pkg">{{ current?.packageName || '' }}</div>
        <div class="current-actions">
          <el-button type="primary" size="large" :disabled="!next" @click="callNext">下一位</el-button>
          <el-button size="large" :disabled="!current" @click="finishCurrent">完成</el-button>
        </div>
      </div>

      <!-- 等待队列 -->
      <div class="queue">
        <div class="queue-title">等待队列({{ waiting.length }} 人)</div>
        <div class="queue-list">
          <div v-for="q in waiting" :key="q.id" class="queue-item">
            <div class="queue-no">{{ q.seqNo }}</div>
            <div class="queue-info">
              <div class="queue-name">{{ q.customerName }}</div>
              <div class="queue-pkg">{{ q.packageName }}</div>
            </div>
            <el-tag :type="statusType(q.status)" effect="dark" size="small">{{ q.status }}</el-tag>
          </div>
          <div v-if="!waiting.length" class="queue-empty">队列已空</div>
        </div>
      </div>
    </div>

    <div class="screen-foot">
      数据每 3 秒轮询一次 · 生产环境改为 WebSocket 推送(STOMP)
    </div>
  </div>
</template>

<script setup>
import { ref, computed, onMounted, onBeforeUnmount } from 'vue'
import { ElMessage } from 'element-plus'
import { listQueue, callQueue, finishQueue } from '@/api/admin'
import { statusType } from '@/utils/format'

const rows = ref([])
const now = ref('')
const current = computed(() => rows.value.find((r) => r.status === '检查中') || null)
const waiting = computed(() => rows.value.filter((r) => r.status === '等待中' || r.status === '已叫号'))
const next = computed(() => waiting.value.find((r) => r.status === '等待中') || null)

let timer = null
let clock = null

async function load() {
  try {
    rows.value = await listQueue()
  } catch (e) { /* 忽略轮询错误 */ }
}

async function callNext() {
  if (!next.value) return
  await callQueue(next.value.id)
  ElMessage.success('已叫号:' + next.value.customerName)
  load()
}

async function finishCurrent() {
  if (!current.value) return
  const res = await finishQueue(current.value.id)
  // 报告记录已建好,但 PDF 要等管理端在「报告上传」页传上来 —— 这里不要说"报告已生成"
  const no = res?.reportNo
    ? `,报告 ${res.reportNo} 已建单(异常 ${res.abnormalCount ?? 0} 项),请到「报告上传」页上传 PDF`
    : ''
  ElMessage.success('已完成' + no)
  load()
}

onMounted(() => {
  load()
  timer = setInterval(load, 3000)
  clock = setInterval(() => {
    now.value = new Date().toLocaleTimeString('zh-CN')
  }, 1000)
  now.value = new Date().toLocaleTimeString('zh-CN')
})

onBeforeUnmount(() => {
  clearInterval(timer)
  clearInterval(clock)
})
</script>

<style scoped>
.screen {
  min-height: calc(100vh - 56px);
  background: radial-gradient(circle at 20% 0%, #123a2e, #0d1b24 60%, #0a1219);
  color: #e8f5f0;
  display: flex;
  flex-direction: column;
  padding: 22px 28px;
}
.screen-head { display: flex; align-items: center; justify-content: space-between; }
.screen-title { font-size: 22px; font-weight: 700; letter-spacing: 1px; }
.screen-meta { display: flex; align-items: center; gap: 14px; font-size: 14px; color: #9fb4ad; }
.dot-live {
  color: #22c55e; border: 1px solid #22c55e; border-radius: 999px;
  padding: 1px 10px; font-size: 12px;
}

.screen-body { flex: 1; display: flex; gap: 24px; margin-top: 22px; }

.current {
  flex: 1 1 42%;
  background: rgba(14, 159, 110, 0.12);
  border: 1px solid rgba(14, 159, 110, 0.45);
  border-radius: 18px;
  padding: 26px;
  display: flex; flex-direction: column; align-items: center; justify-content: center;
  text-align: center;
}
.current-label { font-size: 15px; color: #9fb4ad; letter-spacing: 4px; }
.current-no { font-size: 130px; font-weight: 800; line-height: 1.05; color: #34d399; font-family: ui-monospace, Consolas, monospace; }
.current-name { font-size: 30px; font-weight: 700; margin-top: 4px; }
.current-pkg { font-size: 15px; color: #9fb4ad; margin-top: 6px; }
.current-actions { display: flex; gap: 14px; margin-top: 22px; }

.queue { flex: 1 1 58%; background: rgba(255, 255, 255, 0.04); border: 1px solid rgba(255, 255, 255, 0.08); border-radius: 18px; padding: 20px 22px; overflow-y: auto; }
.queue-title { font-size: 16px; color: #9fb4ad; margin-bottom: 14px; }
.queue-list { display: flex; flex-direction: column; gap: 10px; }
.queue-item {
  display: flex; align-items: center; gap: 16px;
  background: rgba(255, 255, 255, 0.05); border-radius: 12px; padding: 12px 16px;
}
.queue-no {
  width: 52px; height: 52px; border-radius: 12px; flex: 0 0 auto;
  display: flex; align-items: center; justify-content: center;
  background: rgba(52, 211, 153, 0.15); color: #34d399;
  font-size: 24px; font-weight: 800; font-family: ui-monospace, Consolas, monospace;
}
.queue-info { flex: 1; }
.queue-name { font-size: 19px; font-weight: 600; }
.queue-pkg { font-size: 13px; color: #9fb4ad; }
.queue-empty { text-align: center; color: #6b7c76; padding: 40px 0; }

.screen-foot { text-align: center; color: #5d6b66; font-size: 12.5px; margin-top: 16px; }
</style>
