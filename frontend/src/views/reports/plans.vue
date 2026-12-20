<template>
  <div class="plan-reports-view">
    <div class="page-toolbar">
      <div>
        <div class="page-title">测试计划报告</div>
        <div class="page-subtitle">查看测试计划执行报告与关联用例报告</div>
      </div>
      <div class="page-actions">
        <el-select v-model="environmentId" clearable placeholder="全部环境" class="filter-select" @change="handleRefresh">
          <el-option v-for="env in filterOptions.environments" :key="env.id" :label="env.name" :value="env.id" />
        </el-select>
        <el-select v-model="executorId" clearable placeholder="全部执行人" class="filter-select" @change="handleRefresh">
          <el-option v-for="user in filterOptions.users" :key="user.id" :label="user.name" :value="user.id" />
        </el-select>
        <el-select v-model="triggerType" clearable placeholder="全部方式" class="filter-select" @change="handleRefresh">
          <el-option label="手动执行" value="manual" />
          <el-option label="定时任务" value="scheduled" />
        </el-select>
        <el-select v-model="statusFilter" clearable placeholder="全部状态" class="filter-select" @change="handleRefresh">
          <el-option label="执行中" value="running" />
          <el-option label="已完成" value="completed" />
          <el-option label="已取消" value="cancel" />
        </el-select>
        <el-button :icon="Refresh" @click="handleRefresh">刷新</el-button>
      </div>
    </div>

    <section class="report-panel">
      <el-table v-loading="loading" :data="reports" stripe class="reports-table">
        <el-table-column prop="name" label="计划报告名称" min-width="240" show-overflow-tooltip>
          <template #default="{ row }">
            <div class="report-name">
              <el-input
                v-if="inlineEditingId === row.id"
                v-model="inlineName"
                class="inline-name-input"
                size="small"
                maxlength="255"
                :disabled="inlineSaving"
                @click.stop
                @keyup.enter="saveInlineRename(row)"
                @keyup.esc="cancelInlineRename"
                @blur="saveInlineRename(row)"
              />
              <template v-else>
                <span class="report-name-main">{{ row.name || '-' }}</span>
                <el-button
                  class="name-edit-btn"
                  text
                  circle
                  size="small"
                  title="修改计划报告名称"
                  @click.stop="startInlineRename(row)"
                >
                  <el-icon><EditPen /></el-icon>
                </el-button>
              </template>
            </div>
          </template>
        </el-table-column>
        <el-table-column prop="status" label="状态" width="96" align="center">
          <template #default="{ row }">
            <el-tag :type="planReportStatusTagType(row.status)" size="small">{{ planReportStatusLabel(row.status) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="执行环境" min-width="110" show-overflow-tooltip>
          <template #default="{ row }">{{ environmentLabel(row) }}</template>
        </el-table-column>
        <el-table-column label="执行人" width="110" align="center" show-overflow-tooltip>
          <template #default="{ row }">{{ row.userName || '-' }}</template>
        </el-table-column>
        <el-table-column label="执行方式" width="100" align="center">
          <template #default="{ row }">{{ triggerTypeLabel(row.triggerType) }}</template>
        </el-table-column>
        <el-table-column prop="startedAt" label="开始时间" width="176" align="center">
          <template #default="{ row }">{{ formatDateTime(row.startedAt || row.createdAt) }}</template>
        </el-table-column>
        <el-table-column prop="finishedAt" label="结束时间" width="176" align="center">
          <template #default="{ row }">{{ formatDateTime(row.finishedAt) }}</template>
        </el-table-column>
        <el-table-column prop="duration" label="耗时" width="110" align="center">
          <template #default="{ row }">{{ formatReportDuration(row.duration) }}</template>
        </el-table-column>
        <el-table-column prop="totalCases" label="用例个数" width="90" align="center">
          <template #default="{ row }">{{ row.totalCases ?? 0 }}</template>
        </el-table-column>
        <el-table-column label="成功率" width="90" align="center">
          <template #default="{ row }">{{ formatSuccessRate(row.successRate) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="220" align="center" fixed="right">
          <template #default="{ row }">
            <el-button type="primary" link size="small" @click="openDetail(row)">查看</el-button>
            <el-button v-if="row.status === 'running'" type="warning" link size="small" @click="handleCancel(row)">停止执行</el-button>
            <el-button
              type="danger"
              link
              size="small"
              :disabled="row.status !== 'completed' && row.status !== 'cancel'"
              @click="handleDelete(row)"
            >删除</el-button>
          </template>
        </el-table-column>
      </el-table>

      <div v-if="total > 0" class="pagination-wrap">
        <el-pagination
          v-model:current-page="page"
          v-model:page-size="size"
          :page-sizes="[10, 20, 50]"
          :total="total"
          layout="total, sizes, prev, pager, next"
          background
          @current-change="onPageChange"
          @size-change="onSizeChange"
        />
      </div>
      <el-empty v-if="!loading && reports.length === 0" description="暂无测试计划报告" />
    </section>

    <el-drawer v-model="detailVisible" :title="selected?.name || '测试计划报告详情'" size="86%" class="plan-report-drawer">
      <template v-if="selected">
        <el-tabs v-model="activeTab">
          <el-tab-pane label="报告概览" name="overview">
            <div class="plan-overview-pane">
              <ReportOverview :sections="overviewSections">
                <template #summary>
                  <div class="plan-result-summary">
                    <div class="plan-result-head">
                      <el-tag :type="planReportStatusTagType(selected.status)" size="large" effect="dark">
                        {{ planReportStatusLabel(selected.status) }}
                      </el-tag>
                      <span class="ro-summary-item ro-rate"><em>成功率</em><strong>{{ formatSuccessRate(selected.successRate) }}</strong></span>
                      <span class="ro-summary-item"><em>用例总数</em><strong>{{ selected.totalCases ?? 0 }}</strong></span>
                      <span class="ro-summary-item"><em>成功</em><strong class="success-text">{{ selected.successCount ?? 0 }}</strong></span>
                      <span class="ro-summary-item"><em>失败</em><strong class="danger-text">{{ selected.failedCount ?? 0 }}</strong></span>
                      <span class="ro-summary-item"><em>取消</em><strong>{{ selected.cancelCount ?? 0 }}</strong></span>
                      <span class="ro-summary-item"><em>未完成</em><strong>{{ inProgressCount }}</strong></span>
                    </div>
                    <div v-if="(selected.totalCases ?? 0) > 0" class="result-bar">
                      <span v-if="selected.successCount" class="seg success" :style="{ flexGrow: selected.successCount }"></span>
                      <span v-if="selected.failedCount" class="seg danger" :style="{ flexGrow: selected.failedCount }"></span>
                      <span v-if="selected.cancelCount" class="seg cancel" :style="{ flexGrow: selected.cancelCount }"></span>
                      <span v-if="inProgressCount" class="seg remaining" :style="{ flexGrow: inProgressCount }"></span>
                    </div>
                  </div>
                </template>
              </ReportOverview>
              <div v-if="selected.status === 'running'" class="overview-actions">
                <el-button type="warning" @click="handleCancel(selected)">停止执行</el-button>
              </div>
            </div>
          </el-tab-pane>
          <el-tab-pane label="用例报告" name="cases">
            <el-table v-loading="casesLoading" :data="caseReports" stripe class="reports-table">
              <el-table-column prop="name" label="报告名称" min-width="240" show-overflow-tooltip>
                <template #default="{ row }">
                  <div class="report-name">
                    <span class="report-name-main">{{ row.name || '-' }}</span>
                  </div>
                </template>
              </el-table-column>
              <el-table-column prop="status" label="状态" width="96" align="center">
                <template #default="{ row }">
                  <el-tag :type="caseReportStatusTagType(row.status)" size="small">{{ caseReportStatusLabel(row.status) }}</el-tag>
                </template>
              </el-table-column>
              <el-table-column label="执行环境" min-width="110" show-overflow-tooltip>
                <template #default="{ row }">{{ environmentLabel(row) }}</template>
              </el-table-column>
              <el-table-column label="执行人" width="110" align="center" show-overflow-tooltip>
                <template #default="{ row }">{{ row.userName || '-' }}</template>
              </el-table-column>
              <el-table-column label="执行方式" width="100" align="center">
                <template #default="{ row }">{{ triggerTypeLabel(row.triggerType) }}</template>
              </el-table-column>
              <el-table-column prop="createdAt" label="创建时间" width="176" align="center">
                <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
              </el-table-column>
              <el-table-column prop="finishedAt" label="结束时间" width="176" align="center">
                <template #default="{ row }">{{ formatDateTime(row.finishedAt) }}</template>
              </el-table-column>
              <el-table-column prop="duration" label="耗时" width="110" align="center">
                <template #default="{ row }">{{ formatReportDuration(row.duration) }}</template>
              </el-table-column>
              <el-table-column label="操作" width="120" align="center" fixed="right">
                <template #default="{ row }">
                  <el-button type="primary" link size="small" @click="openCaseReport(row, 'overview')">查看报告</el-button>
                </template>
              </el-table-column>
            </el-table>
            <div v-if="casesTotal > 0" class="pagination-wrap">
              <el-pagination
                v-model:current-page="casesPage"
                v-model:page-size="casesSize"
                :page-sizes="[10, 20, 50]"
                :total="casesTotal"
                layout="total, sizes, prev, pager, next"
                background
                @current-change="loadCases"
                @size-change="onCasesSizeChange"
              />
            </div>
          </el-tab-pane>
        </el-tabs>
      </template>
    </el-drawer>
    <ReportDetailDrawer
      v-model="caseDetailVisible"
      :report="caseDetailReport"
      :initial-tab="caseDetailTab"
      @steps-finished="onCaseReportStepsFinished"
    />
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Refresh, EditPen } from '@element-plus/icons-vue'
import { useProjectStore } from '@/stores/project'
import {
  cancelPlanReport,
  deletePlanReport,
  getPlanReport,
  getPlanReportCases,
  getPlanReports,
  getReportFilterOptions,
  renamePlanReport,
} from '@/api/reports'
import ReportDetailDrawer from '@/components/reports/ReportDetailDrawer.vue'
import ReportOverview from '@/components/reports/ReportOverview.vue'
import { getLoginMethods, type LoginMethod } from '@/api/cases'
import { formatDate } from '@/utils'
import {
  caseReportStatusLabel,
  caseReportStatusTagType,
  formatReportDuration,
  formatSuccessRate,
  planReportStatusLabel,
  planReportStatusTagType,
  triggerTypeLabel,
} from '@/utils/reportStatus'
import {
  buildExecutionConfigItems,
  type OverviewItem,
  type OverviewSection,
} from '@/utils/reportOverview'
import type { PlanReport, Report } from '@/types'

const route = useRoute()
const router = useRouter()
const projectStore = useProjectStore()
const loading = ref(false)
const reports = ref<PlanReport[]>([])
const total = ref(0)
const page = ref(1)
const size = ref(10)

const environmentId = ref('')
const executorId = ref<number | undefined>(undefined)
const triggerType = ref('')
const statusFilter = ref('')
const filterOptions = ref<{ users: { id: number; name: string }[]; environments: { id: string; name: string }[] }>({
  users: [],
  environments: [],
})

const detailVisible = ref(false)
const selected = ref<PlanReport | null>(null)
const activeTab = ref<'overview' | 'cases'>('overview')
const caseReports = ref<Report[]>([])
const casesTotal = ref(0)
const casesPage = ref(1)
const casesSize = ref(10)
const casesLoading = ref(false)
const caseDetailVisible = ref(false)
const caseDetailReport = ref<Report | null>(null)
const caseDetailTab = ref<'overview' | 'native' | 'api' | 'rootCause'>('overview')
const loginMethods = ref<LoginMethod[]>([])
let pollTimer: number | null = null

const openCaseReport = (row: Report, tab: 'overview' | 'native' | 'api' | 'rootCause' = 'overview') => {
  if (!row?.id) return
  caseDetailReport.value = row
  caseDetailTab.value = tab
  caseDetailVisible.value = true
}

const onCaseReportStepsFinished = () => {
  if (detailVisible.value && selected.value?.id) void refreshDetail(true)
}

const stopPolling = () => {
  if (pollTimer !== null) {
    window.clearInterval(pollTimer)
    pollTimer = null
  }
}

const ensurePolling = () => {
  const running = detailVisible.value && selected.value?.status === 'running'
  if (running && pollTimer === null) {
    pollTimer = window.setInterval(async () => {
      if (!detailVisible.value || !selected.value?.id) {
        stopPolling()
        return
      }
      await refreshDetail(false)
      if (selected.value?.status !== 'running') {
        stopPolling()
        await loadCases()
        await loadReports(false)
      }
    }, 3000)
  } else if (!running) {
    stopPolling()
  }
}

const inlineEditingId = ref<number | null>(null)
const inlineName = ref('')
const inlineSaving = ref(false)

const inProgressCount = computed(() => {
  const totalCases = selected.value?.totalCases ?? 0
  const done = (selected.value?.successCount ?? 0) + (selected.value?.failedCount ?? 0) + (selected.value?.cancelCount ?? 0)
  return Math.max(totalCases - done, 0)
})

const overviewSections = computed<OverviewSection[]>(() => {
  const report = selected.value
  if (!report) return []
  const basicItems: OverviewItem[] = [
    { label: '计划名称', value: report.planName || '-' },
    { label: '报告名称', value: report.name || '-' },
    { label: '执行环境', value: environmentLabel(report) },
    { label: '执行人', value: report.userName || '-' },
    { label: '触发方式', value: triggerTypeLabel(report.triggerType) },
    { label: '开始时间', value: formatDateTime(report.startedAt || report.createdAt) },
    { label: '结束时间', value: formatDateTime(report.finishedAt) },
    { label: '耗时', value: formatReportDuration(report.duration) },
    { label: '批次 ID', value: report.batchId || '-', mono: true },
  ]
  const configItems = buildExecutionConfigItems(report.executionConfig, loginMethods.value, { includeConcurrency: true })
  const configNote = report.executionConfigLegacy && configItems.length
    ? '历史报告未记录配置快照，展示计划当前配置'
    : ''
  return [
    { title: '基本信息', items: basicItems },
    {
      title: '执行配置',
      note: configNote,
      emptyText: '未配置计划执行配置，计划内用例按各自执行配置执行',
      items: configItems,
    },
  ]
})

const loadLoginMethods = async (projectId?: string) => {
  if (!projectId) {
    loginMethods.value = []
    return
  }
  try {
    loginMethods.value = await getLoginMethods(projectId)
  } catch {
    loginMethods.value = []
  }
}

const formatDateTime = (d?: string | null) => d ? formatDate(d, 'YYYY-MM-DD HH:mm:ss') : '-'
const environmentLabel = (row: { environmentId?: string | null; environmentName?: string | null }) => {
  if (!row.environmentId && !row.environmentName) return '跟随用例环境'
  return row.environmentName || '（已删除）'
}

const buildQuery = (p?: number, s?: number) => ({
  page: p ?? page.value,
  size: s ?? size.value,
  projectId: projectStore.currentProject?.id,
  environmentId: environmentId.value || undefined,
  executorId: executorId.value ?? undefined,
  triggerType: triggerType.value || undefined,
  status: statusFilter.value || undefined,
})

const loadReports = async (resetPage = false) => {
  loading.value = true
  try {
    if (resetPage) page.value = 1
    const res = await getPlanReports(buildQuery())
    reports.value = res.items || []
    total.value = res.total || 0
  } catch (e) {
    console.error('获取测试计划报告失败', e)
  } finally {
    loading.value = false
  }
}

const handleRefresh = () => {
  loadReports(true)
}

const onPageChange = (p: number) => {
  page.value = p
  loadReports(false)
}

const onSizeChange = (s: number) => {
  page.value = 1
  size.value = s
  loadReports(false)
}

const loadCases = async () => {
  if (!selected.value?.id) return
  casesLoading.value = true
  try {
    const res = await getPlanReportCases(selected.value.id, { page: casesPage.value, size: casesSize.value })
    caseReports.value = res.items || []
    casesTotal.value = res.total || 0
  } catch (e) {
    console.error('获取计划关联用例报告失败', e)
  } finally {
    casesLoading.value = false
  }
}

const onCasesSizeChange = (s: number) => {
  casesPage.value = 1
  casesSize.value = s
  loadCases()
}

const refreshDetail = async (reloadCases = true) => {
  if (!selected.value?.id) return
  try {
    selected.value = await getPlanReport(selected.value.id)
    if (reloadCases) await loadCases()
    ensurePolling()
  } catch (e) {
    console.error('刷新计划报告详情失败', e)
  }
}

const openDetail = async (row: PlanReport) => {
  selected.value = row
  activeTab.value = 'overview'
  casesPage.value = 1
  detailVisible.value = true
  void loadLoginMethods(row.projectId)
  await refreshDetail(true)
  ensurePolling()
}

const startInlineRename = (row: PlanReport) => {
  if (!row.id) return
  inlineEditingId.value = row.id
  inlineName.value = row.name || ''
  nextTick(() => {
    const input = document.querySelector('.inline-name-input input') as HTMLInputElement | null
    input?.focus()
    input?.select()
  })
}

const cancelInlineRename = () => {
  inlineEditingId.value = null
  inlineName.value = ''
}

const saveInlineRename = async (row: PlanReport) => {
  if (inlineSaving.value || inlineEditingId.value !== row.id || !row.id) return
  const name = inlineName.value.trim()
  if (!name) {
    ElMessage.warning('计划报告名称不能为空')
    return
  }
  if (name === (row.name || '')) {
    cancelInlineRename()
    return
  }
  inlineSaving.value = true
  try {
    const updated = await renamePlanReport(row.id, name)
    row.name = (updated as PlanReport | undefined)?.name || name
    if (selected.value?.id === row.id) {
      selected.value = { ...selected.value, name: row.name }
    }
    ElMessage.success('计划报告名称已修改')
    cancelInlineRename()
  } catch (e: any) {
    ElMessage.error(e?.response?.data?.error || '修改失败')
  } finally {
    inlineSaving.value = false
  }
}

const handleCancel = async (row: PlanReport) => {
  if (!row.id) return
  try {
    await ElMessageBox.confirm(`确定停止执行计划报告"${row.name || row.id}"吗？未执行的用例将全部取消。`, '停止执行', { type: 'warning' })
    await cancelPlanReport(row.id)
    ElMessage.success('已停止执行')
    await loadReports(false)
    if (detailVisible.value && selected.value?.id === row.id) await refreshDetail(true)
  } catch (e: any) {
    if (e !== 'cancel') ElMessage.error(e?.response?.data?.error || '停止执行失败')
  }
}

const handleDelete = async (row: PlanReport) => {
  if (!row.id) return
  try {
    await ElMessageBox.confirm(`确定删除计划报告"${row.name || row.id}"吗？关联的用例报告将一并删除。`, '删除确认', { type: 'warning' })
    await deletePlanReport(row.id)
    ElMessage.success('删除成功')
    if (selected.value?.id === row.id) {
      detailVisible.value = false
      selected.value = null
    }
    await loadReports(false)
  } catch (e: any) {
    if (e !== 'cancel') ElMessage.error(e?.response?.data?.error || '删除失败')
  }
}

const loadFilterOptions = async (projectId?: string) => {
  try {
    const options = await getReportFilterOptions(projectId)
    filterOptions.value = {
      users: options?.users || [],
      environments: options?.environments || [],
    }
  } catch {
    filterOptions.value = { users: [], environments: [] }
  }
}

watch(() => projectStore.currentProject?.id, async id => {
  environmentId.value = ''
  executorId.value = undefined
  await loadFilterOptions(id)
  handleRefresh()
})

watch(detailVisible, visible => {
  if (!visible) stopPolling()
  else ensurePolling()
})

/** 路由 query.planReportId：计划执行后跳转而来，自动打开对应计划报告详情 */
const openPlanReportFromQuery = async () => {
  const raw = route.query.planReportId
  const rawId = Array.isArray(raw) ? raw[0] : raw
  if (!rawId) return
  const reportId = Number(rawId)
  if (!Number.isFinite(reportId)) return
  const nextQuery = { ...route.query }
  delete nextQuery.planReportId
  void router.replace({ path: route.path, query: nextQuery })
  try {
    const report = await getPlanReport(reportId)
    if (report?.id) await openDetail(report)
  } catch (e: any) {
    ElMessage.error(e?.response?.data?.error || e?.message || '获取计划报告详情失败')
  }
}

watch(() => route.query.planReportId, (id) => {
  if (id) void openPlanReportFromQuery()
})

onMounted(async () => {
  await loadFilterOptions(projectStore.currentProject?.id)
  await loadReports(true)
  await openPlanReportFromQuery()
})

onBeforeUnmount(() => {
  stopPolling()
})
</script>

<style lang="scss" scoped>
.plan-reports-view { display: flex; flex-direction: column; gap: 16px; }
.page-toolbar {
  display: flex; justify-content: space-between; align-items: center; gap: 16px; flex-wrap: wrap;
  background: var(--color-bg-card); padding: 18px 20px; border: 1px solid var(--color-border-lighter);
  border-radius: var(--border-radius-large);
}
.page-actions { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; }
.page-title { font-size: 18px; font-weight: 600; color: var(--color-text-primary); }
.page-subtitle { margin-top: 4px; font-size: 12px; color: var(--color-text-secondary); }
.filter-select { width: 140px; }
.report-panel { background: var(--color-bg-card); border: 1px solid var(--color-border-lighter); border-radius: var(--border-radius-large); padding: 18px; }
.reports-table {
  width: 100%;
  :deep(.el-table__header th) { font-weight: 500; }
  :deep(.el-table__row) { height: 52px; }
}
.report-name { display: flex; align-items: center; gap: 4px; min-width: 0; }
.report-name-main { font-weight: 500; color: var(--color-text-primary); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.name-edit-btn { flex-shrink: 0; opacity: 0.45; color: var(--color-text-secondary); transition: opacity 0.15s; }
.name-edit-btn:hover, .name-edit-btn:focus-visible { opacity: 1; }
.inline-name-input { width: 220px; max-width: 100%; }
.report-name-meta { font-size: 12px; color: var(--color-text-secondary); }
.pagination-wrap { display: flex; justify-content: center; padding: 16px 0 4px; }
.plan-overview-pane { min-height: calc(86vh - 180px); }
.plan-result-head { display: flex; align-items: baseline; flex-wrap: wrap; gap: 10px 22px; }
.ro-summary-item {
  display: inline-flex; align-items: baseline; gap: 6px; font-size: 13px;
  em { font-style: normal; color: var(--color-text-secondary); font-size: 12px; }
  strong { color: var(--color-text-primary); font-weight: 500; }
}
.ro-rate strong { font-size: 18px; font-weight: 600; }
.result-bar {
  display: flex; height: 6px; margin-top: 12px; overflow: hidden; border-radius: 3px;
  background: var(--color-border-lighter);
}
.result-bar .seg { flex: 1 1 0; min-width: 0; }
.result-bar .seg.success { background: var(--color-success, #67c23a); }
.result-bar .seg.danger { background: var(--color-danger, #f56c6c); }
.result-bar .seg.cancel { background: var(--color-text-secondary); }
.result-bar .seg.remaining { background: var(--color-border-base); }
.success-text { color: var(--color-success, #67c23a) !important; }
.danger-text { color: var(--color-danger, #f56c6c) !important; }
.overview-actions { display: flex; align-items: center; gap: 12px; padding-top: 14px; margin-top: 4px; border-top: 1px solid var(--color-border-lighter); }
</style>
