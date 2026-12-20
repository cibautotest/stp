<template>
  <div class="exec-steps-panel">
    <div v-if="showReportLink" class="report-link-bar">
      <span class="report-link-label">所属测试报告</span>
      <button
        type="button"
        class="report-link-btn"
        :title="reportName || `查看报告 #${reportId} 详情`"
        @click="openReportDetail"
      >
        <span class="report-link-name">{{ reportName || `报告 #${reportId}` }}</span>
        <el-icon class="report-link-icon"><TopRight /></el-icon>
      </button>
    </div>
    <div class="steps-head">
      <div class="head-left">
        <el-tag :type="reportTagType" size="small" effect="light">{{ reportStatusLabel }}</el-tag>
        <span v-if="steps.length" class="head-progress">{{ doneCount }}/{{ steps.length }} 步</span>
        <span v-if="activeStep" class="head-current" :title="activeStep.label">当前：{{ activeStep.label }}</span>
      </div>
    </div>

    <div v-if="steps.length" class="steps-body">
      <aside ref="listRef" class="steps-list" @scroll="onListScroll">
        <div v-if="isPinned" class="live-return-bar">
          <div class="live-return-info">
            <span class="live-return-title">已锁定查看 #{{ selectedStep?.index }} 步骤</span>
            <span class="live-return-desc">执行仍在继续，可点击回到实时跟随最新步骤</span>
          </div>
          <el-button type="primary" class="live-return-btn" @click="backToLive">回到实时</el-button>
        </div>
        <template v-for="section in sections" :key="section.key">
          <button
            v-if="section.key === 'login'"
            type="button"
            class="phase-toggle"
            @click="loginExpanded = !loginExpanded"
          >
            <el-icon class="phase-arrow"><component :is="loginExpanded ? ArrowDown : ArrowRight" /></el-icon>
            <span>登录阶段</span>
            <span class="phase-count">{{ loginDone }}/{{ section.steps.length }}</span>
            <el-tag v-if="section.steps.some(s => s.status === 'error')" size="small" type="danger" effect="plain">有失败</el-tag>
            <el-tag v-else-if="section.steps.every(s => s.status === 'success' || s.status === 'error')" size="small" type="success" effect="plain">已完成</el-tag>
          </button>
          <div
            v-for="step in section.steps"
            v-show="section.key !== 'login' || loginExpanded"
            :key="step.index"
            :data-step-index="step.index"
            class="step-item"
            :class="[
              `is-${step.status}`,
              { 'is-selected': selectedStep?.index === step.index, 'is-clickable': isCompleted(step) },
            ]"
            @click="selectStep(step)"
          >
            <span class="step-status-icon">
              <el-icon v-if="step.status === 'success'" class="ic-success"><CircleCheckFilled /></el-icon>
              <el-icon v-else-if="step.status === 'error'" class="ic-error"><CircleCloseFilled /></el-icon>
              <el-icon v-else-if="step.status === 'running'" class="ic-running spinning"><Loading /></el-icon>
              <el-icon v-else class="ic-pending"><Clock /></el-icon>
            </span>
            <span class="step-index">{{ step.index }}</span>
            <div class="step-main">
              <div class="step-label" :title="step.label">{{ step.label }}</div>
              <div v-if="step.errorMessage" class="step-error" :title="step.errorMessage">{{ step.errorMessage }}</div>
            </div>
            <span v-if="step.durationMs != null" class="step-duration">{{ formatDuration(step.durationMs) }}</span>
          </div>
        </template>
      </aside>

      <section class="steps-preview">
        <template v-if="selectedStep">
          <div class="preview-meta">
            <span class="preview-index">#{{ selectedStep.index }}</span>
            <span class="preview-label" :title="selectedStep.label">{{ selectedStep.label }}</span>
            <el-tag size="small" :type="stepTagType(selectedStep.status)">{{ stepStatusLabel(selectedStep.status) }}</el-tag>
          </div>
          <div v-if="selectedStep.errorMessage" class="preview-error">{{ selectedStep.errorMessage }}</div>
          <div class="preview-shot">
            <el-image
              v-if="selectedStep.screenshotUrl"
              :key="selectedStep.screenshotUrl"
              :src="selectedStep.screenshotUrl"
              :preview-src-list="[selectedStep.screenshotUrl]"
              fit="contain"
              preview-teleported
              class="shot-img"
            >
              <template #placeholder>
                <div class="shot-placeholder">截图加载中…</div>
              </template>
              <template #error>
                <div class="shot-placeholder">截图加载失败</div>
              </template>
            </el-image>
            <div v-else class="shot-placeholder">
              {{ selectedStep.status === 'error' ? '该步骤失败时未获取到截图' : '该步骤暂无截图' }}
            </div>
          </div>
          <div v-if="!finished && !isPinned" class="preview-hint">实时跟随最新完成的步骤，点击左侧已完成步骤可锁定查看</div>
        </template>
        <div v-else class="preview-empty">
          <el-icon class="empty-icon"><Picture /></el-icon>
          <p>{{ emptyPreviewText }}</p>
        </div>
      </section>
    </div>

    <div v-else class="steps-empty">
      <el-skeleton v-if="loading" :rows="4" animated />
      <el-empty v-else :description="emptyListText" :image-size="72" />
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ArrowDown, ArrowRight, CircleCheckFilled, CircleCloseFilled, Clock, Loading, Picture, TopRight } from '@element-plus/icons-vue'
import { getReportSteps, type ReportStepView } from '@/api/reports'
import { formatStepDuration, isCompletedStep, resolveDisplayStep } from '@/utils/executionSteps'

/**
 * 执行记录面板（报告详情页签 / 计划报告抽屉 / 用例列表与详情抽屉共用）
 * - 报告非终态时每 1 秒轮询步骤接口；终态后展示最终结果并停止轮询
 * - 左侧：登录阶段折叠 + 业务步骤；右侧：选中已完成步骤的截图（默认跟随最新完成步骤）
 * - 用户点击已完成步骤后锁定查看，可点「回到实时」恢复自动跟随
 */
const props = withDefaults(defineProps<{
  reportId?: number | string | null
  pollMs?: number
  /** 顶部展示所属测试报告名称，点击跳转到报告详情（用例详情页打开时启用） */
  showReportLink?: boolean
}>(), {
  reportId: null,
  pollMs: 1000,
  showReportLink: false,
})

const emit = defineEmits<{
  (e: 'finished', reportStatus: string): void
}>()

const router = useRouter()
const reportName = ref('')
const loading = ref(false)
const loadError = ref('')
const reportStatus = ref('')
const finished = ref(false)
const steps = ref<ReportStepView[]>([])
const pinnedIndex = ref<number | null>(null)
const loginExpanded = ref(false)
const listRef = ref<HTMLElement | null>(null)

let timer: ReturnType<typeof setTimeout> | null = null
let requestSeq = 0
let disposed = false
let programmaticScroll = false
let suppressAutoScroll = false
let suppressTimer: number | null = null
let lastAutoStepKey = ''

const loginSteps = computed(() => steps.value.filter((s) => s.phase === 'login'))
const businessSteps = computed(() => steps.value.filter((s) => s.phase !== 'login'))
const completedSteps = computed(() => steps.value.filter((s) => isCompleted(s)))
const doneCount = computed(() => completedSteps.value.length)
const activeStep = computed(() => steps.value.find((s) => s.status === 'running') || null)
const loginDone = computed(() => loginSteps.value.filter((s) => isCompleted(s)).length)

const sections = computed(() => {
  const out: Array<{ key: 'login' | 'business'; steps: ReportStepView[] }> = []
  if (loginSteps.value.length) out.push({ key: 'login', steps: loginSteps.value })
  if (businessSteps.value.length) out.push({ key: 'business', steps: businessSteps.value })
  return out
})

const selectedStep = computed<ReportStepView | null>(() => resolveDisplayStep(steps.value, pinnedIndex.value, finished.value))

const isPinned = computed(() => {
  if (pinnedIndex.value == null) return false
  const pinned = steps.value.find((s) => s.index === pinnedIndex.value)
  return !!pinned && isCompleted(pinned)
})

const reportStatusLabel = computed(() => ({
  pending: '排队中',
  starting: '启动中',
  running: '执行中',
  success: '成功',
  error: '失败',
  cancel: '已取消',
} as Record<string, string>)[reportStatus.value] || (reportStatus.value || '加载中'))

const reportTagType = computed(() => ({
  pending: 'info',
  starting: 'info',
  running: 'warning',
  success: 'success',
  error: 'danger',
  cancel: 'info',
} as Record<string, 'info' | 'warning' | 'success' | 'danger'>)[reportStatus.value] || 'info')

const emptyPreviewText = computed(() => {
  if (activeStep.value) return `等待「${activeStep.value.label}」执行完成…`
  if (steps.value.length) return '等待步骤执行完成…'
  return '暂无步骤数据'
})

const emptyListText = computed(() => {
  if (loadError.value) return loadError.value
  if (finished.value) return '该报告暂无执行记录（历史报告或未产生步骤数据）'
  return '正在等待执行步骤…'
})

function isCompleted(step: ReportStepView): boolean {
  return isCompletedStep(step)
}

function stepStatusLabel(status: string): string {
  return ({ pending: '待执行', running: '执行中', success: '成功', error: '失败' } as Record<string, string>)[status] || status
}

function stepTagType(status: string): 'info' | 'warning' | 'success' | 'danger' {
  return ({ pending: 'info', running: 'warning', success: 'success', error: 'danger' } as Record<string, 'info' | 'warning' | 'success' | 'danger'>)[status] || 'info'
}

function formatDuration(ms: number): string {
  return formatStepDuration(ms)
}

function clearTimer(): void {
  if (timer != null) {
    clearTimeout(timer)
    timer = null
  }
}

function schedule(): void {
  clearTimer()
  if (disposed || finished.value || !props.reportId) return
  timer = setTimeout(() => { void load() }, props.pollMs)
}

function preloadLatestShot(): void {
  const url = completedSteps.value[completedSteps.value.length - 1]?.screenshotUrl
  if (url && typeof Image !== 'undefined') {
    const img = new Image()
    img.src = url
  }
}

async function load(): Promise<void> {
  if (!props.reportId || disposed) return
  const seq = ++requestSeq
  if (!steps.value.length) loading.value = true
  try {
    const res = await getReportSteps(props.reportId)
    if (disposed || seq !== requestSeq) return
    loadError.value = ''
    reportStatus.value = res.status
    reportName.value = res.reportName || ''
    finished.value = !!res.finished
    steps.value = Array.isArray(res.steps) ? res.steps : []
    if (pinnedIndex.value != null) {
      const pinned = steps.value.find((s) => s.index === pinnedIndex.value)
      if (!pinned || !isCompleted(pinned)) pinnedIndex.value = null
    }
    preloadLatestShot()
    if (finished.value) {
      clearTimer()
      emit('finished', reportStatus.value)
    }
  } catch (e: any) {
    if (disposed || seq !== requestSeq) return
    loadError.value = e?.response?.data?.error || e?.message || '加载执行记录失败'
  } finally {
    if (!disposed && seq === requestSeq) {
      loading.value = false
      schedule()
    }
  }
}

function selectStep(step: ReportStepView): void {
  if (!isCompleted(step)) return
  pinnedIndex.value = step.index
}

function backToLive(): void {
  pinnedIndex.value = null
}

/** 跳转到所属报告的详情页面（报告中心按 reportId 自动打开详情抽屉） */
function openReportDetail(): void {
  if (!props.reportId) return
  void router.push({ path: '/reports/cases', query: { reportId: String(props.reportId) } })
}

function scrollToStep(index: number): void {
  const container = listRef.value
  if (!container) return
  const el = container.querySelector(`[data-step-index="${index}"]`) as HTMLElement | null
  if (!el) return
  programmaticScroll = true
  el.scrollIntoView({ block: 'nearest' })
  window.setTimeout(() => { programmaticScroll = false }, 150)
}

function onListScroll(): void {
  if (programmaticScroll) return
  suppressAutoScroll = true
  if (suppressTimer != null) window.clearTimeout(suppressTimer)
  suppressTimer = window.setTimeout(() => { suppressAutoScroll = false }, 4000)
}

watch(
  () => `${activeStep.value?.index ?? completedSteps.value[completedSteps.value.length - 1]?.index ?? ''}:${steps.value.length}`,
  (key) => {
    const current = activeStep.value?.index ?? completedSteps.value[completedSteps.value.length - 1]?.index ?? null
    if (current == null || key === lastAutoStepKey) return
    lastAutoStepKey = key
    // 当前步骤变化后恢复自动滚动（一轮内用户手动滚动过也不抢）
    if (suppressAutoScroll) return
    scrollToStep(current)
  },
  { flush: 'post' },
)

watch(
  () => props.reportId,
  (id) => {
    clearTimer()
    requestSeq++
    steps.value = []
    reportStatus.value = ''
    reportName.value = ''
    finished.value = false
    pinnedIndex.value = null
    loginExpanded.value = false
    loadError.value = ''
    loading.value = false
    lastAutoStepKey = ''
    if (id) void load()
  },
  { immediate: true },
)

onBeforeUnmount(() => {
  disposed = true
  clearTimer()
  requestSeq++
  if (suppressTimer != null) window.clearTimeout(suppressTimer)
})
</script>

<style lang="scss" scoped>
:global(.case-steps-drawer .el-drawer__body),
:global(.plan-steps-drawer .el-drawer__body) {
  height: calc(100vh - 64px);
  display: flex;
  flex-direction: column;
}

.exec-steps-panel {
  display: flex;
  flex-direction: column;
  height: 100%;
  min-height: 420px;
  flex: 1;
  background: var(--el-bg-color, #fff);
  color: var(--el-text-color-primary, #303133);
}

.report-link-bar {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 10px 14px;
  border-bottom: 1px solid var(--el-border-color-lighter, #ebeef5);
  background: var(--el-color-primary-light-9, #ecf5ff);
  flex-shrink: 0;
}

.report-link-label {
  font-size: 13px;
  color: var(--el-text-color-regular, #606266);
  flex-shrink: 0;
}

.report-link-btn {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  min-width: 0;
  padding: 2px 6px;
  border: none;
  border-radius: 4px;
  background: transparent;
  color: var(--el-color-primary, #409eff);
  font-size: 14px;
  font-weight: 600;
  cursor: pointer;
  transition: background-color 0.15s ease;

  &:hover {
    background: var(--el-color-primary-light-8, #d9ecff);
    text-decoration: underline;
  }
}

.report-link-name {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  max-width: 520px;
}

.report-link-icon {
  font-size: 14px;
  flex-shrink: 0;
}

.steps-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 10px 14px;
  border-bottom: 1px solid var(--el-border-color-lighter, #ebeef5);
  flex-shrink: 0;
}

.head-left {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}

.head-progress {
  font-size: 13px;
  color: var(--el-text-color-regular, #606266);
  flex-shrink: 0;
}

.head-current {
  font-size: 13px;
  color: var(--el-text-color-secondary, #909399);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.steps-body {
  display: flex;
  flex: 1;
  min-height: 0;
}

.steps-list {
  width: 340px;
  flex-shrink: 0;
  border-right: 1px solid var(--el-border-color-lighter, #ebeef5);
  overflow-y: auto;
  padding: 8px;
}

.live-return-bar {
  position: sticky;
  top: -8px;
  z-index: 2;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin: -8px -8px 8px;
  padding: 10px 12px;
  background: var(--el-color-primary-light-9, #ecf5ff);
  border-bottom: 1px solid var(--el-color-primary-light-5, #b3d8ff);
  border-radius: 0 0 8px 8px;
  box-shadow: 0 2px 6px rgba(64, 158, 255, 0.12);
}

.live-return-info {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
}

.live-return-title {
  font-size: 13px;
  font-weight: 600;
  color: var(--el-color-primary, #409eff);
}

.live-return-desc {
  font-size: 12px;
  color: var(--el-text-color-secondary, #909399);
}

.live-return-btn {
  flex-shrink: 0;
  font-weight: 600;
}

.phase-toggle {
  display: flex;
  align-items: center;
  gap: 6px;
  width: 100%;
  padding: 8px 10px;
  margin-bottom: 6px;
  border: 1px solid var(--el-border-color-lighter, #ebeef5);
  border-radius: 6px;
  background: var(--el-fill-color-light, #f5f7fa);
  color: var(--el-text-color-primary, #303133);
  font-size: 13px;
  font-weight: 600;
  cursor: pointer;
}

.phase-count {
  margin-left: auto;
  font-weight: 400;
  color: var(--el-text-color-secondary, #909399);
  font-size: 12px;
}

.phase-arrow {
  font-size: 12px;
}

.step-item {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  padding: 8px 10px;
  border-radius: 6px;
  border: 1px solid transparent;
  font-size: 13px;
  transition: background-color 0.15s ease, border-color 0.15s ease;

  &.is-clickable {
    cursor: pointer;
  }

  &.is-clickable:hover {
    background: var(--el-fill-color-light, #f5f7fa);
  }

  &.is-selected {
    background: var(--el-color-primary-light-9, #ecf5ff);
    border-color: var(--el-color-primary-light-5, #b3d8ff);
  }

  &.is-running {
    background: var(--el-color-warning-light-9, #fdf6ec);
  }

  &.is-pending {
    color: var(--el-text-color-secondary, #909399);
  }
}

.step-status-icon {
  display: inline-flex;
  align-items: center;
  padding-top: 2px;
  flex-shrink: 0;
}

.ic-success {
  color: var(--el-color-success, #67c23a);
}

.ic-error {
  color: var(--el-color-danger, #f56c6c);
}

.ic-running {
  color: var(--el-color-primary, #409eff);
}

.ic-pending {
  color: var(--el-text-color-placeholder, #a8abb2);
}

.spinning {
  animation: step-spin 1s linear infinite;
}

@keyframes step-spin {
  from { transform: rotate(0deg); }
  to { transform: rotate(360deg); }
}

.step-index {
  min-width: 18px;
  text-align: right;
  font-size: 12px;
  color: var(--el-text-color-secondary, #909399);
  padding-top: 2px;
  flex-shrink: 0;
}

.step-main {
  flex: 1;
  min-width: 0;
}

.step-label {
  line-height: 1.45;
  word-break: break-word;
  display: -webkit-box;
  -webkit-line-clamp: 3;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.step-error,
.preview-error {
  margin-top: 4px;
  font-size: 12px;
  line-height: 1.4;
  color: var(--el-color-danger, #f56c6c);
  word-break: break-word;
}

.step-duration {
  font-size: 12px;
  color: var(--el-text-color-secondary, #909399);
  flex-shrink: 0;
  padding-top: 2px;
}

.steps-preview {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  padding: 12px 16px;
  background: var(--el-fill-color-lighter, #fafafa);
  overflow: hidden;
}

.preview-meta {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 8px;
  min-width: 0;
}

.preview-index {
  font-size: 12px;
  color: var(--el-text-color-secondary, #909399);
  flex-shrink: 0;
}

.preview-label {
  flex: 1;
  min-width: 0;
  font-size: 13px;
  font-weight: 600;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.preview-shot {
  flex: 1;
  min-height: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  border: 1px solid var(--el-border-color-lighter, #ebeef5);
  border-radius: 8px;
  background: #fff;
  overflow: hidden;
}

.shot-img {
  width: 100%;
  height: 100%;
}

.shot-placeholder {
  display: flex;
  align-items: center;
  justify-content: center;
  width: 100%;
  height: 100%;
  min-height: 220px;
  color: var(--el-text-color-secondary, #909399);
  font-size: 13px;
  text-align: center;
  padding: 16px;
}

.preview-hint {
  margin-top: 8px;
  font-size: 12px;
  color: var(--el-text-color-secondary, #909399);
  text-align: center;
  flex-shrink: 0;
}

.preview-empty {
  flex: 1;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 10px;
  color: var(--el-text-color-secondary, #909399);
  font-size: 13px;
}

.empty-icon {
  font-size: 36px;
  opacity: 0.5;
}

.steps-empty {
  flex: 1;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 24px;
}

@media (max-width: 900px) {
  .steps-body {
    flex-direction: column;
  }

  .steps-list {
    width: 100%;
    max-height: 240px;
    border-right: none;
    border-bottom: 1px solid var(--el-border-color-lighter, #ebeef5);
  }
}
</style>
