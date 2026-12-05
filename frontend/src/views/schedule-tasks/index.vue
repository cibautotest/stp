<template>
  <div class="schedule-view">
    <div class="toolbar">
      <div class="toolbar-left">
        <span class="project-scope">当前项目：{{ currentProjectName }}</span>
      </div>
      <div class="toolbar-right">
        <el-button type="primary" @click="showCreateDialog">
          <el-icon><Plus /></el-icon>新建定时任务
        </el-button>
        <el-button @click="loadData"><el-icon><Refresh /></el-icon>刷新</el-button>
      </div>
    </div>

    <div class="table-card">
      <el-table :data="tasks" v-loading="loading" stripe empty-text="暂无定时任务，点击右上角新建">
        <el-table-column label="任务名称" min-width="170">
          <template #default="{ row }">
            <div class="task-cell">
              <span class="task-name">{{ row.name }}</span>
              <el-tag size="small" effect="plain" :type="row.targetType === 'PLAN' ? 'warning' : 'info'">
                {{ row.targetType === 'PLAN' ? '计划' : '用例集' }}
              </el-tag>
            </div>
            <div v-if="row.description" class="task-desc">{{ row.description }}</div>
          </template>
        </el-table-column>
        <el-table-column label="执行对象" min-width="110">
          <template #default="{ row }">
            <el-link v-if="row.targetType === 'PLAN'" type="primary" @click="router.push('/plans')">
              {{ row.planName || row.planId }}
            </el-link>
            <el-tooltip v-else :content="(row.caseNames || []).join('、')" placement="top" :disabled="!(row.caseNames && row.caseNames.length)">
              <span>{{ row.caseCount || 0 }} 条用例</span>
            </el-tooltip>
          </template>
        </el-table-column>
        <el-table-column label="周期" min-width="120">
          <template #default="{ row }">
            <el-tooltip :content="row.cronExpression" placement="top">
              <span>{{ row.cronDescription || row.cronExpression }}</span>
            </el-tooltip>
          </template>
        </el-table-column>
        <el-table-column label="环境" width="100">
          <template #default="{ row }">
            <span>{{ row.environmentName || '跟随用例' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="启用" width="70" align="center">
          <template #default="{ row }">
            <el-switch :model-value="row.enabled" @change="handleToggle(row, $event)" />
          </template>
        </el-table-column>
        <el-table-column label="上次执行" min-width="150">
          <template #default="{ row }">
            <div v-if="row.lastRunAt" class="last-run">
              <el-tag size="small" :type="statusTagType(row.lastRunStatus)">{{ statusLabel(row.lastRunStatus) }}</el-tag>
              <span class="time">{{ formatTime(row.lastRunAt) }}</span>
            </div>
            <span v-else class="muted">—</span>
            <div v-if="row.lastError" class="error-hint" :title="row.lastError">{{ row.lastError }}</div>
          </template>
        </el-table-column>
        <el-table-column label="下次执行" min-width="130">
          <template #default="{ row }">
            <span v-if="row.nextFireTimes && row.nextFireTimes.length">{{ formatTime(row.nextFireTimes[0]) }}</span>
            <span v-else class="muted">—</span>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="272" align="center" fixed="right">
          <template #default="{ row }">
            <el-button text size="small" type="success" @click="handleRunNow(row)">立即执行</el-button>
            <el-button text size="small" @click="showHistory(row)">历史</el-button>
            <el-button text size="small" type="primary" @click="showEditDialog(row)">编辑</el-button>
            <el-button text size="small" type="danger" @click="handleDelete(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
    </div>

    <!-- 新建 / 编辑 -->
    <el-dialog
      v-model="dialogVisible"
      :title="isEditing ? '编辑定时任务' : '新建定时任务'"
      width="860px"
      :close-on-click-modal="false"
    >
      <el-form label-position="top">
        <el-row :gutter="16">
          <el-col :span="12">
            <el-form-item label="所属项目">
              <span class="project-fixed">{{ currentProjectName }}</span>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="任务名称" required>
              <el-input v-model="form.name" placeholder="如：每日回归" maxlength="128" />
            </el-form-item>
          </el-col>
        </el-row>

        <el-form-item label="执行对象" required>
          <el-radio-group v-model="form.targetType">
            <el-radio label="PLAN">测试计划</el-radio>
            <el-radio label="CASE">用例集（快照）</el-radio>
          </el-radio-group>
        </el-form-item>

        <el-form-item v-if="form.targetType === 'PLAN'" label="选择测试计划" required>
          <el-select v-model="form.planId" placeholder="请选择测试计划" class="full-width" filterable>
            <el-option v-for="plan in planOptions" :key="plan.id" :label="plan.name" :value="plan.id" />
          </el-select>
          <div v-if="!planOptions.length" class="form-hint">当前项目还没有测试计划，请先在「测试计划」页创建</div>
        </el-form-item>

        <el-form-item v-else label="选择用例" required>
          <div class="case-picker">
            <el-transfer
              v-model="form.caseIds"
              :data="caseTransferData"
              :titles="['可选用例', '已选用例']"
              filterable
              filter-placeholder="搜索用例"
            />
            <el-collapse-transition>
            <div v-if="form.caseIds.length" class="order-panel">
              <div class="order-head">执行顺序（快照）</div>
              <div v-for="(caseId, index) in form.caseIds" :key="caseId" class="order-item">
                <span class="order-index">{{ index + 1 }}</span>
                <span class="order-name">{{ caseNameOf(caseId) }}</span>
                <el-button text size="small" :disabled="index === 0" @click="moveCase(index, -1)">上移</el-button>
                <el-button text size="small" :disabled="index === form.caseIds.length - 1" @click="moveCase(index, 1)">下移</el-button>
              </div>
            </div>
            </el-collapse-transition>
          </div>
        </el-form-item>

        <el-form-item label="执行周期" required>
          <div class="cron-editor">
            <el-radio-group v-model="form.cron.mode" class="cron-mode">
              <el-radio-button label="DAILY">每天</el-radio-button>
              <el-radio-button label="WEEKLY">每周</el-radio-button>
              <el-radio-button label="MONTHLY">每月</el-radio-button>
              <el-radio-button label="CUSTOM">自定义</el-radio-button>
            </el-radio-group>

            <div class="cron-fields">
              <el-time-picker
                v-if="form.cron.mode !== 'CUSTOM'"
                v-model="cronTime"
                format="HH:mm"
                value-format="HH:mm"
                placeholder="选择时间"
                class="time-picker"
              />
              <el-select
                v-if="form.cron.mode === 'WEEKLY'"
                v-model="form.cron.weekdays"
                multiple
                collapse-tags
                placeholder="选择星期"
                class="weekday-select"
              >
                <el-option v-for="opt in WEEK_OPTIONS" :key="opt.value" :label="opt.label" :value="opt.value" />
              </el-select>
              <el-input-number
                v-if="form.cron.mode === 'MONTHLY'"
                v-model="form.cron.monthDay"
                :min="1"
                :max="28"
                controls-position="right"
                class="month-day"
              />
              <span v-if="form.cron.mode === 'MONTHLY'" class="cron-suffix">日</span>
              <el-input
                v-if="form.cron.mode === 'CUSTOM'"
                v-model="form.cron.custom"
                placeholder="5 段 cron：分 时 日 月 周，如 0 2 * * *"
                class="cron-custom"
              />
            </div>

            <div class="cron-preview">
              <span class="cron-raw">{{ cronExpression || '（未填写）' }}</span>
              <el-tag v-if="previewOk" size="small" type="success">{{ previewDescription }}</el-tag>
              <el-tag v-else size="small" type="danger">{{ previewError || '表达式无效' }}</el-tag>
            </div>
            <el-collapse-transition>
            <div v-if="previewOk && previewNextTimes.length" class="cron-next">
              <span class="next-label">接下来：</span>
              <span v-for="(t, i) in previewNextTimes" :key="i" class="next-item">{{ t }}</span>
            </div>
            </el-collapse-transition>
          </div>
        </el-form-item>

        <el-row :gutter="16">
          <el-col :span="12">
            <el-form-item label="执行环境">
              <el-select v-model="form.environmentId" placeholder="留空则跟随各用例/项目当前环境" clearable class="full-width">
                <el-option v-for="env in envOptions" :key="env.id" :label="env.name" :value="env.id" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="启用">
              <el-switch v-model="form.enabled" />
              <span class="form-hint inline">停用后不再按周期触发，可随时重新启用</span>
            </el-form-item>
          </el-col>
        </el-row>

        <el-form-item label="备注">
          <el-input v-model="form.description" type="textarea" :rows="2" maxlength="500" placeholder="可选" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="confirmSave">保存</el-button>
      </template>
    </el-dialog>

    <!-- 执行历史 -->
    <el-drawer v-model="historyVisible" :title="`执行历史 · ${historyTask?.name || ''}`" size="720px">
      <el-table :data="runs" v-loading="runsLoading" stripe size="small" empty-text="暂无执行记录">
        <el-table-column label="触发时间" min-width="140">
          <template #default="{ row }">{{ formatTime(row.triggerTime) }}</template>
        </el-table-column>
        <el-table-column label="来源" width="90" align="center">
          <template #default="{ row }">
            <el-tag size="small" effect="plain" :type="row.triggerSource === 'MANUAL' ? 'warning' : 'info'">
              {{ row.triggerSource === 'MANUAL' ? '手动' : '定时' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="100" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="statusTagType(row.status)">{{ statusLabel(row.status) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="成功/失败/总数" width="130" align="center">
          <template #default="{ row }">
            <span class="ok">{{ row.successCount || 0 }}</span> / <span class="fail">{{ row.failedCount || 0 }}</span> / {{ row.totalCases || 0 }}
          </template>
        </el-table-column>
        <el-table-column label="耗时" width="100" align="center">
          <template #default="{ row }">{{ formatDuration(row.duration) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="180" align="center">
          <template #default="{ row }">
            <el-button v-if="row.batchId" text size="small" type="primary" @click="openProgress(row.batchId)">查看进度</el-button>
            <el-button v-if="row.mergedReportUrl" text size="small" @click="openReport(row.mergedReportUrl)">合并报告</el-button>
          </template>
        </el-table-column>
      </el-table>
      <div v-if="runs.length && runs.some(r => r.errorMessage)" class="run-errors">
        <div v-for="run in runs.filter(r => r.errorMessage)" :key="`err-${run.id}`" class="run-error-item">
          <span class="run-error-time">{{ formatTime(run.triggerTime) }}</span>
          <span>{{ run.errorMessage }}</span>
        </div>
      </div>
    </el-drawer>

    <BatchProgressDialog v-model="progressVisible" :batch-id="progressBatchId" />
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Refresh } from '@element-plus/icons-vue'
import { useProjectStore, usePlanStore, useCaseStore } from '@/stores'
import { useScheduleStore } from '@/stores/schedules'
import BatchProgressDialog from '@/components/BatchProgressDialog.vue'
import { getEnvironments } from '@/api/environments'
import {
  createScheduledTask,
  updateScheduledTask,
  getScheduledTaskRuns,
  runScheduledTaskNow,
  previewCron
} from '@/api/schedule'
import type { ScheduledTaskView, ScheduledTaskRunView } from '@/api/schedule'
import type { Environment } from '@/types'

type CronMode = 'DAILY' | 'WEEKLY' | 'MONTHLY' | 'CUSTOM'

interface CronForm {
  mode: CronMode
  time: string
  weekdays: number[]
  monthDay: number
  custom: string
}

const WEEK_OPTIONS = [
  { value: 2, label: '周一' },
  { value: 3, label: '周二' },
  { value: 4, label: '周三' },
  { value: 5, label: '周四' },
  { value: 6, label: '周五' },
  { value: 7, label: '周六' },
  { value: 1, label: '周日' }
]

const router = useRouter()
const projectStore = useProjectStore()
const planStore = usePlanStore()
const caseStore = useCaseStore()
const scheduleStore = useScheduleStore()

const currentProjectId = computed(() => projectStore.currentProject?.id || '')
const currentProjectName = computed(() => projectStore.currentProject?.name || '未选择项目')
const loading = computed(() => scheduleStore.loading)
const tasks = computed(() => scheduleStore.tasks)

const dialogVisible = ref(false)
const isEditing = ref(false)
const editingId = ref<string | null>(null)
const saving = ref(false)
const envOptions = ref<Environment[]>([])

const form = ref({
  projectId: '',
  name: '',
  description: '',
  targetType: 'PLAN' as 'PLAN' | 'CASE',
  planId: '' as string | null,
  caseIds: [] as string[],
  environmentId: '' as string | null,
  enabled: true,
  cron: { mode: 'DAILY', time: '02:00', weekdays: [2], monthDay: 1, custom: '0 2 * * *' } as CronForm
})

const cronTime = computed({
  get: () => form.value.cron.time,
  set: (value: string) => { form.value.cron.time = value }
})

const cronExpression = computed(() => buildCron(form.value.cron))
const previewOk = ref(false)
const previewDescription = ref('')
const previewNextTimes = ref<string[]>([])
const previewError = ref('')
let previewTimer: ReturnType<typeof setTimeout> | null = null

const planOptions = computed(() =>
  (planStore.plans || []).filter(p => !form.value.projectId || p.projectId === form.value.projectId)
)

const caseTransferData = computed(() =>
  (caseStore.cases || [])
    .filter(c => !form.value.projectId || (c as any).projectId === form.value.projectId)
    .map(c => ({ key: c.id, label: c.name || c.id }))
)

function buildCron(cron: CronForm): string {
  const rawTime = cron.time || '02:00'
  const [hour, minute] = rawTime.split(':')
  const h = String(Number(hour || 0))
  const m = String(Number(minute || 0))
  if (cron.mode === 'DAILY') return `${m} ${h} * * *`
  if (cron.mode === 'WEEKLY') {
    const days = [...cron.weekdays].sort((a, b) => a - b)
    return `${m} ${h} * * ${days.length ? days.join(',') : '*'}`
  }
  if (cron.mode === 'MONTHLY') return `${m} ${h} ${cron.monthDay || 1} * *`
  return (cron.custom || '').trim()
}

function parseCron(cronExpression: string): CronForm {
  const fields = (cronExpression || '').trim().split(/\s+/)
  const fallback: CronForm = { mode: 'CUSTOM', time: '02:00', weekdays: [2], monthDay: 1, custom: cronExpression || '' }
  if (fields.length !== 5) return fallback
  const [minute, hour, dayOfMonth, , dayOfWeek] = fields
  if (!/^\d+$/.test(minute) || !/^\d+$/.test(hour)) return fallback
  const time = `${String(hour).padStart(2, '0')}:${String(minute).padStart(2, '0')}`
  if (dayOfWeek !== '*' && dayOfWeek !== '?') {
    const days = dayOfWeek.split(',').map(d => Number(d)).filter(d => d >= 1 && d <= 7)
    return { mode: 'WEEKLY', time, weekdays: days.length ? days : [2], monthDay: 1, custom: cronExpression }
  }
  if (dayOfMonth !== '*' && dayOfMonth !== '?') {
    const day = Number(dayOfMonth)
    return { mode: 'MONTHLY', time, weekdays: [2], monthDay: day >= 1 && day <= 28 ? day : 1, custom: cronExpression }
  }
  return { mode: 'DAILY', time, weekdays: [2], monthDay: 1, custom: cronExpression }
}

async function schedulePreview() {
  if (previewTimer) clearTimeout(previewTimer)
  previewTimer = setTimeout(async () => {
    const expression = cronExpression.value
    if (!expression) {
      previewOk.value = false
      previewError.value = '请填写 cron 表达式'
      return
    }
    try {
      const res = await previewCron(expression, 5)
      previewOk.value = true
      previewDescription.value = res?.description || ''
      previewNextTimes.value = Array.isArray(res?.nextTimes) ? res.nextTimes : []
      previewError.value = ''
    } catch (e: any) {
      previewOk.value = false
      previewNextTimes.value = []
      previewDescription.value = ''
      previewError.value = e?.response?.data?.error || '表达式无效'
    }
  }, 400)
}

watch(cronExpression, () => { schedulePreview() })

function caseNameOf(caseId: string): string {
  const hit = (caseStore.cases || []).find(c => c.id === caseId)
  return hit?.name || caseId
}

function moveCase(index: number, delta: number) {
  const list = [...form.value.caseIds]
  const target = index + delta
  if (target < 0 || target >= list.length) return
  const [item] = list.splice(index, 1)
  list.splice(target, 0, item)
  form.value.caseIds = list
}

async function loadData() {
  await projectStore.fetchProjects().catch(() => {})
  const projectId = currentProjectId.value
  await Promise.all([
    projectId ? planStore.fetchPlans(projectId).catch(() => {}) : Promise.resolve(),
    caseStore.fetchCases().catch(() => {})
  ])
  await scheduleStore.fetchTasks(projectId || undefined)
}

// 顶部切换项目后，本页数据跟随刷新
watch(currentProjectId, (id, prev) => {
  if (!id || id === prev) return
  loadData()
})

async function loadEnvironments(projectId: string) {
  if (!projectId) {
    envOptions.value = []
    return
  }
  try {
    const res = await getEnvironments(projectId)
    envOptions.value = Array.isArray(res) ? res : []
  } catch {
    envOptions.value = []
  }
}

function showCreateDialog() {
  isEditing.value = false
  editingId.value = null
  form.value = {
    projectId: currentProjectId.value,
    name: '',
    description: '',
    targetType: 'PLAN',
    planId: '',
    caseIds: [],
    environmentId: '',
    enabled: true,
    cron: { mode: 'DAILY', time: '02:00', weekdays: [2], monthDay: 1, custom: '0 2 * * *' }
  }
  loadEnvironments(form.value.projectId)
  dialogVisible.value = true
  schedulePreview()
}

function showEditDialog(task: ScheduledTaskView) {
  isEditing.value = true
  editingId.value = task.id
  form.value = {
    projectId: task.projectId,
    name: task.name,
    description: task.description || '',
    targetType: task.targetType === 'PLAN' ? 'PLAN' : 'CASE',
    planId: task.planId || '',
    caseIds: task.targetType === 'CASE' ? [...(task.caseIds || [])] : [],
    environmentId: task.environmentId || '',
    enabled: task.enabled,
    cron: parseCron(task.cronExpression)
  }
  loadEnvironments(task.projectId)
  dialogVisible.value = true
  schedulePreview()
}

async function confirmSave() {
  if (!form.value.projectId) {
    ElMessage.warning('请先在顶部导航栏选择当前项目')
    return
  }
  if (!form.value.name.trim()) {
    ElMessage.warning('请输入任务名称')
    return
  }
  if (form.value.targetType === 'PLAN' && !form.value.planId) {
    ElMessage.warning('请选择测试计划')
    return
  }
  if (form.value.targetType === 'CASE' && !form.value.caseIds.length) {
    ElMessage.warning('请选择至少一条用例')
    return
  }
  if (!previewOk.value) {
    ElMessage.warning(previewError.value || 'cron 表达式无效')
    return
  }
  const payload = {
    projectId: form.value.projectId,
    name: form.value.name.trim(),
    description: form.value.description.trim(),
    targetType: form.value.targetType,
    planId: form.value.targetType === 'PLAN' ? form.value.planId : null,
    caseIds: form.value.targetType === 'CASE' ? form.value.caseIds : [],
    cronExpression: cronExpression.value,
    environmentId: form.value.environmentId || null,
    enabled: form.value.enabled
  }
  saving.value = true
  try {
    if (isEditing.value && editingId.value) {
      await updateScheduledTask(editingId.value, payload)
      ElMessage.success('定时任务已更新')
    } else {
      await createScheduledTask(payload)
      ElMessage.success('定时任务已创建')
    }
    dialogVisible.value = false
    await scheduleStore.fetchTasks(currentProjectId.value || undefined)
  } catch (e: any) {
    ElMessage.error(e?.response?.data?.error || '保存失败')
  } finally {
    saving.value = false
  }
}

async function handleToggle(task: ScheduledTaskView, value: any) {
  try {
    await scheduleStore.toggleTask(task.id, !!value)
    ElMessage.success(value ? '已启用' : '已停用')
  } catch (e: any) {
    ElMessage.error(e?.response?.data?.error || '操作失败')
    await scheduleStore.fetchTasks(currentProjectId.value || undefined)
  }
}

async function handleRunNow(task: ScheduledTaskView) {
  try {
    const run = await runScheduledTaskNow(task.id)
    if (run?.status === 'SKIPPED') {
      ElMessage.warning(run.errorMessage || '上一轮尚未结束，本次已跳过')
    } else if (run?.status === 'FAILED' || run?.status === 'NO_CASES') {
      ElMessage.error(run.errorMessage || '执行失败')
    } else {
      ElMessage.success('已提交执行')
      if (run?.batchId) openProgress(run.batchId)
    }
    await scheduleStore.fetchTasks(currentProjectId.value || undefined)
  } catch (e: any) {
    ElMessage.error(e?.response?.data?.error || '执行失败')
  }
}

async function handleDelete(task: ScheduledTaskView) {
  try {
    await ElMessageBox.confirm(`确定删除定时任务"${task.name}"吗？删除后不再按周期执行。`, '删除确认', { type: 'warning' })
    await scheduleStore.removeTask(task.id)
    ElMessage.success('已删除')
  } catch (e: any) {
    if (e !== 'cancel') ElMessage.error('删除失败')
  }
}

// 执行历史
const historyVisible = ref(false)
const historyTask = ref<ScheduledTaskView | null>(null)
const runs = ref<ScheduledTaskRunView[]>([])
const runsLoading = ref(false)

async function showHistory(task: ScheduledTaskView) {
  historyTask.value = task
  historyVisible.value = true
  runsLoading.value = true
  try {
    const res = await getScheduledTaskRuns(task.id, 20)
    runs.value = Array.isArray(res) ? res : []
  } catch {
    runs.value = []
  } finally {
    runsLoading.value = false
  }
}

// 进度弹窗
const progressVisible = ref(false)
const progressBatchId = ref('')

function openProgress(batchId: string) {
  if (!batchId) return
  progressBatchId.value = batchId
  progressVisible.value = true
}

function openReport(url: string) {
  window.open(url, '_blank')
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

function formatDuration(ms?: number): string {
  if (!ms || ms < 0) return '—'
  const seconds = Math.round(ms / 1000)
  if (seconds < 60) return `${seconds}s`
  const minutes = Math.floor(seconds / 60)
  return `${minutes}m${seconds % 60}s`
}

function statusTagType(status?: string | null): string {
  if (status === 'SUCCESS') return 'success'
  if (status === 'FAILED') return 'danger'
  if (status === 'RUNNING') return 'warning'
  if (status === 'SKIPPED') return 'info'
  if (status === 'NO_CASES') return 'info'
  return 'info'
}

function statusLabel(status?: string | null): string {
  const map: Record<string, string> = {
    SUCCESS: '成功',
    FAILED: '失败',
    RUNNING: '执行中',
    SKIPPED: '已跳过',
    NO_CASES: '无用例'
  }
  return status ? (map[status] || status) : '—'
}

onMounted(() => {
  loadData()
})
</script>

<style lang="scss" scoped>
// 卡片统一为 1px 边框、无阴影；颜色全部引用设计变量
.schedule-view {
  .toolbar {
    display: flex; justify-content: space-between; align-items: center; margin-bottom: 16px;
    background: var(--color-bg-card); padding: 16px 20px; border: 1px solid var(--color-border-lighter);
    border-radius: var(--border-radius-large);
    .toolbar-left, .toolbar-right { display: flex; align-items: center; gap: 12px; }
    .project-scope {
      display: inline-flex; align-items: center; gap: 6px; font-size: 14px; font-weight: 500; color: var(--color-text-primary);
      .el-icon { color: var(--color-text-secondary); }
    }
  }
  .table-card {
    background: var(--color-bg-card); border: 1px solid var(--color-border-lighter);
    border-radius: var(--border-radius-large); padding: 8px 4px;
  }
  .task-cell { display: flex; align-items: center; gap: 8px; }
  .task-name { font-weight: 500; color: var(--color-text-primary); }
  .task-desc { font-size: 12px; color: var(--color-text-secondary); margin-top: 2px; }
  .last-run { display: flex; align-items: center; gap: 6px; .time { font-size: 12px; color: var(--color-text-regular); } }
  .error-hint {
    margin-top: 2px; font-size: 12px; color: var(--el-color-danger);
    max-width: 220px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap;
  }
  .muted { color: var(--color-text-placeholder); }
  .full-width { width: 100%; }
  .project-fixed { font-size: 14px; color: var(--color-text-primary); }
  .form-hint { font-size: 12px; color: var(--color-text-secondary); margin-top: 4px; &.inline { margin-left: 8px; margin-top: 0; } }
  .case-picker {
    width: 100%;
    :deep(.el-transfer) { display: flex; align-items: center; justify-content: center; gap: 4px; }
    :deep(.el-transfer-panel) { width: 300px; }
    :deep(.el-transfer__buttons) { padding: 0 12px; flex: 0 0 auto; }
    .order-panel {
      margin-top: 10px; border: 1px dashed var(--color-border-base); border-radius: var(--border-radius-base); padding: 8px 12px;
      max-height: 160px; overflow-y: auto;
      .order-head { font-size: 12px; color: var(--color-text-secondary); margin-bottom: 4px; }
      .order-item {
        display: flex; align-items: center; gap: 8px; font-size: 13px; color: var(--color-text-primary);
        .order-index { width: 18px; color: var(--color-text-secondary); }
        .order-name { flex: 1; min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
      }
    }
  }
  .cron-editor {
    width: 100%;
    .cron-mode { margin-bottom: 10px; }
    .cron-fields { display: flex; align-items: center; gap: 12px; flex-wrap: wrap; }
    .time-picker { width: 140px; }
    .weekday-select { width: 260px; }
    .month-day { width: 110px; }
    .cron-suffix { color: var(--color-text-regular); }
    .cron-custom { width: 320px; }
    .cron-preview { display: flex; align-items: center; gap: 10px; margin-top: 10px; }
    .cron-raw {
      font-family: ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, "Liberation Mono", "Courier New", monospace;
      font-size: 12px; color: var(--color-text-regular); background: var(--color-bg-hover);
      padding: 2px 8px; border-radius: var(--border-radius-small);
    }
    .cron-next {
      margin-top: 6px; font-size: 12px; color: var(--color-text-secondary);
      .next-label { color: var(--color-text-secondary); }
      .next-item { margin-right: 12px; color: var(--color-text-regular); }
    }
  }
  .run-errors {
    margin-top: 12px;
    .run-error-item { font-size: 12px; color: var(--el-color-danger); line-height: 1.8; }
    .run-error-time { color: var(--color-text-secondary); margin-right: 8px; }
  }
  .ok { color: var(--el-color-success); }
  .fail { color: var(--el-color-danger); }
}
</style>
