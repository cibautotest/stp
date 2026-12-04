<template>
  <div class="chart-card schedule-board">
    <div class="board-head">
      <div class="board-title-wrap">
        <h3 class="board-title">执行中的定时任务</h3>
        <el-tag v-if="running.length" size="small" type="primary" effect="dark">{{ running.length }} 个执行中</el-tag>
      </div>
      <div class="board-head-right">
        <span v-if="lastUpdated" class="board-hint">更新于 {{ lastUpdated }}</span>
        <el-button text size="small" type="primary" @click="goTasks">查看全部 →</el-button>
      </div>
    </div>

    <div v-if="running.length" class="running-list">
      <div v-for="item in running" :key="item.runId" class="running-item">
        <div class="running-main">
          <div class="running-title">
            <span class="task-name">{{ item.taskName }}</span>
            <el-tag size="small" effect="plain" :type="item.targetType === 'PLAN' ? 'warning' : 'info'">
              {{ item.targetType === 'PLAN' ? '计划' : '用例集' }}
            </el-tag>
            <el-tag v-if="item.projectName" size="small" effect="plain" type="info">{{ item.projectName }}</el-tag>
            <el-tag v-if="item.triggerSource === 'MANUAL'" size="small" effect="plain">手动触发</el-tag>
          </div>
          <el-progress
            :percentage="percent(item)"
            :stroke-width="6"
            :status="item.failed > 0 ? 'exception' : undefined"
          />
          <div class="running-meta">
            <span>{{ (item.success || 0) + (item.failed || 0) }}/{{ item.total || 0 }} 完成</span>
            <span class="ok">成功 {{ item.success || 0 }}</span>
            <span class="fail">失败 {{ item.failed || 0 }}</span>
            <span>{{ formatTime(item.triggerTime) }} 起 · 已运行 {{ formatElapsed(item.elapsedSeconds) }}</span>
          </div>
        </div>
        <div class="running-actions">
          <el-button size="small" type="primary" plain :disabled="!item.batchId" @click="openProgress(item.batchId || '')">
            查看进度
          </el-button>
        </div>
      </div>
    </div>
    <div v-else class="board-empty">
      <span>当前没有执行中的定时任务</span>
      <span v-if="upcoming.length" class="empty-next">
        ，下一次：{{ upcoming[0].taskName }} · {{ formatTime(upcoming[0].nextFireTime) }}
      </span>
    </div>

    <div v-if="upcoming.length || recentFailed.length" class="board-footer">
      <div v-if="upcoming.length" class="footer-block">
        <span class="block-label">待执行</span>
        <span v-for="u in upcoming" :key="u.taskId" class="chip">
          {{ u.taskName }} · {{ formatTime(u.nextFireTime) }}
        </span>
      </div>
      <div v-if="recentFailed.length" class="footer-block">
        <span class="block-label fail-label">最近失败</span>
        <span
          v-for="f in recentFailed"
          :key="f.runId"
          class="chip fail-chip"
          :title="f.message || ''"
          @click="openProgress(f.batchId || '')"
        >
          {{ f.taskName }} · {{ failureLabel(f) }} · {{ formatTime(f.triggerTime) }}
        </span>
      </div>
    </div>

    <BatchProgressDialog v-model="progressVisible" :batch-id="progressBatchId" />
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import BatchProgressDialog from '@/components/BatchProgressDialog.vue'
import { useScheduleStore } from '@/stores/schedules'
import type { ScheduledRecentFailure, ScheduledRunningTask } from '@/api/schedule'

const POLL_INTERVAL_MS = 10000

const router = useRouter()
const scheduleStore = useScheduleStore()

const running = computed(() => scheduleStore.overview.running || [])
const upcoming = computed(() => scheduleStore.overview.upcoming || [])
const recentFailed = computed(() => scheduleStore.overview.recentFailed || [])

const lastUpdated = ref('')
const progressVisible = ref(false)
const progressBatchId = ref('')
let pollTimer: ReturnType<typeof setInterval> | null = null

function percent(item: ScheduledRunningTask): number {
  if (!item.total) return 0
  const done = (item.success || 0) + (item.failed || 0)
  return Math.min(100, Math.round((done / item.total) * 100))
}

function failureLabel(item: ScheduledRecentFailure): string {
  if (item.status === 'SKIPPED') return '因上一轮未结束跳过'
  if (item.status === 'NO_CASES') return '无用例可执行'
  return '执行失败'
}

function pad(n: number): string {
  return String(n).padStart(2, '0')
}

function formatTime(value?: string | null): string {
  if (!value) return '—'
  const d = new Date(value)
  if (Number.isNaN(d.getTime())) return String(value)
  return `${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}`
}

function formatElapsed(seconds?: number): string {
  const total = Math.max(0, Math.floor(seconds || 0))
  if (total < 60) return `${total} 秒`
  const minutes = Math.floor(total / 60)
  if (minutes < 60) return `${minutes} 分钟`
  const hours = Math.floor(minutes / 60)
  return `${hours} 小时 ${minutes % 60} 分钟`
}

function openProgress(batchId: string) {
  if (!batchId) return
  progressBatchId.value = batchId
  progressVisible.value = true
}

function goTasks() {
  router.push('/schedule-tasks')
}

async function refresh() {
  await scheduleStore.fetchOverview()
  const now = new Date()
  lastUpdated.value = `${pad(now.getHours())}:${pad(now.getMinutes())}:${pad(now.getSeconds())}`
}

onMounted(() => {
  refresh()
  pollTimer = setInterval(refresh, POLL_INTERVAL_MS)
})

onUnmounted(() => {
  if (pollTimer) {
    clearInterval(pollTimer)
    pollTimer = null
  }
})
</script>

<style lang="scss" scoped>
.schedule-board {
  margin-bottom: 20px;
  .board-head {
    display: flex; align-items: center; justify-content: space-between; margin-bottom: 12px;
    .board-title-wrap { display: flex; align-items: center; gap: 8px; }
    .board-title {
      margin: 0; font-size: 16px; font-weight: 600; color: #303133;
      padding-left: 10px; border-left: 4px solid var(--el-color-primary);
    }
    .board-head-right { display: flex; align-items: center; gap: 8px; }
    .board-hint { font-size: 12px; color: #909399; }
  }
  .running-list { display: flex; flex-direction: column; gap: 12px; }
  .running-item {
    display: flex; align-items: center; gap: 16px;
    padding: 12px 14px; border-radius: 8px;
    background: #f7fbff; border: 1px solid #e3effc;
    .running-main { flex: 1; min-width: 0; }
    .running-title { display: flex; align-items: center; gap: 8px; margin-bottom: 8px; }
    .task-name { font-weight: 600; color: #303133; }
    .running-meta {
      display: flex; flex-wrap: wrap; gap: 14px; margin-top: 8px;
      font-size: 12px; color: #909399;
      .ok { color: #67c23a; }
      .fail { color: #f56c6c; }
    }
    .running-actions { flex: 0 0 auto; }
  }
  .board-empty {
    padding: 18px 14px; border-radius: 8px; background: #fafafa;
    font-size: 13px; color: #909399;
    .empty-next { color: #606266; }
  }
  .board-footer {
    display: flex; flex-direction: column; gap: 8px; margin-top: 12px;
    .footer-block { display: flex; flex-wrap: wrap; align-items: center; gap: 8px; }
    .block-label { font-size: 12px; color: #909399; }
    .fail-label { color: #f56c6c; }
    .chip {
      font-size: 12px; color: #606266; background: #f4f4f5;
      padding: 2px 10px; border-radius: 10px;
    }
    .fail-chip { background: #fef0f0; color: #f56c6c; cursor: pointer; }
  }
}
</style>
