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
// 与首页其它卡片同一套外观：1px 边框、无阴影；颜色全部引用设计变量
.schedule-board {
  min-width: 0;
  margin-bottom: 4px;
  padding: 20px;
  background: var(--color-bg-card);
  border: 1px solid var(--color-border-lighter);
  border-radius: var(--border-radius-large);

  .board-head {
    display: flex; align-items: center; justify-content: space-between; gap: 12px; margin-bottom: 12px;
    .board-title-wrap { display: flex; align-items: center; gap: 8px; min-width: 0; }
    .board-title {
      margin: 0; font-size: 15px; font-weight: 600; line-height: 24px;
      color: var(--color-text-primary); white-space: nowrap;
    }
    .board-head-right { display: flex; align-items: center; gap: 8px; }
    .board-hint { font-size: 12px; color: var(--color-text-secondary); }
  }
  .running-list { display: flex; flex-direction: column; gap: 12px; }
  .running-item {
    display: flex; align-items: center; gap: 16px;
    padding: 12px 14px; border-radius: var(--border-radius-base);
    background: var(--el-color-primary-light-9); border: 1px solid var(--el-color-primary-light-7);
    .running-main { flex: 1; min-width: 0; }
    .running-title { display: flex; align-items: center; flex-wrap: wrap; gap: 8px; margin-bottom: 8px; }
    .task-name { font-weight: 500; color: var(--color-text-primary); }
    .running-meta {
      display: flex; flex-wrap: wrap; gap: 14px; margin-top: 8px;
      font-size: 12px; color: var(--color-text-secondary);
      .ok { color: var(--el-color-success); }
      .fail { color: var(--el-color-danger); }
    }
    .running-actions { flex: 0 0 auto; }
  }
  .board-empty {
    padding: 16px 14px; border-radius: var(--border-radius-base);
    background: var(--color-bg-page); border: 1px solid var(--color-border-extra-light);
    font-size: 13px; color: var(--color-text-secondary);
    .empty-next { color: var(--color-text-regular); }
  }
  .board-footer {
    display: flex; flex-direction: column; gap: 8px; margin-top: 12px;
    .footer-block { display: flex; flex-wrap: wrap; align-items: center; gap: 8px; }
    .block-label { font-size: 12px; color: var(--color-text-secondary); }
    .fail-label { color: var(--el-color-danger); }
    .chip {
      font-size: 12px; color: var(--color-text-regular); background: var(--color-bg-hover);
      padding: 2px 10px; border-radius: 999px;
    }
    .fail-chip { background: var(--el-color-danger-light-9); color: var(--el-color-danger); cursor: pointer; }
  }
}
</style>
