<template>
  <div class="reports-view">
    <div class="page-toolbar">
      <div>
        <div class="page-title">测试用例报告</div>
        <div class="page-subtitle">查看用例执行报告、批量合并报告与接口请求记录</div>
      </div>
      <div class="page-actions">
        <el-select v-model="directoryId" clearable placeholder="全部目录" class="filter-select" @change="handleRefresh">
          <el-option v-for="directory in directories" :key="directory.id" :label="directory.name" :value="directory.id" />
        </el-select>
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
          <el-option label="未执行" value="pending" />
          <el-option label="启动中" value="starting" />
          <el-option label="执行中" value="running" />
          <el-option label="成功" value="success" />
          <el-option label="失败" value="error" />
          <el-option label="已取消" value="cancel" />
        </el-select>
        <el-button :icon="Refresh" @click="handleRefresh">刷新</el-button>
      </div>
    </div>

    <section class="report-panel">
      <el-table v-loading="reportStore.loading" :data="reportStore.reports" stripe class="reports-table">
        <el-table-column prop="name" label="报告名称" min-width="240" show-overflow-tooltip>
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
                  title="修改报告名称"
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
          <template #default="{ row }">{{ formatDuration(row.duration) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="180" align="center" fixed="right">
          <template #default="{ row }">
            <el-button type="primary" link size="small" @click="openReportDetail(row, 'overview')">查看报告</el-button>
            <el-button type="danger" link size="small" :disabled="!isTerminalReportStatus(row.status)" @click="deleteReport(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>

      <div v-if="reportStore.total > 0" class="pagination-wrap">
        <el-pagination
          v-model:current-page="reportStore.page"
          v-model:page-size="reportStore.size"
          :page-sizes="[10, 20, 50]"
          :total="reportStore.total"
          layout="total, sizes, prev, pager, next"
          background
          @current-change="onPageChange"
          @size-change="onSizeChange"
        />
      </div>

      <el-empty v-if="!reportStore.loading && reportStore.reports.length === 0" description="暂无测试报告" />
    </section>
    <ReportDetailDrawer
      v-model="detailVisible"
      :report="selectedReport"
      :initial-tab="detailTab"
      @steps-finished="onStepsReportFinished"
    />
  </div>
</template>

<script setup lang="ts">
import { nextTick, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Refresh, EditPen } from '@element-plus/icons-vue'
import { useReportStore } from '@/stores'
import { useProjectStore } from '@/stores/project'
import { getCaseDirectories, type CaseDirectory } from '@/api/cases'
import { getReportDetail, renameReport, getReportFilterOptions } from '@/api/reports'
import { formatDate } from '@/utils'
import {
  caseReportStatusLabel,
  caseReportStatusTagType,
  isTerminalReportStatus,
  triggerTypeLabel,
} from '@/utils/reportStatus'
import type { Report } from '@/types'
import ReportDetailDrawer from '@/components/reports/ReportDetailDrawer.vue'

const route = useRoute()
const router = useRouter()
const reportStore = useReportStore()
const projectStore = useProjectStore()
const directories = ref<CaseDirectory[]>([])
const directoryId = ref('')
const environmentId = ref('')
const executorId = ref<number | undefined>(undefined)
const triggerType = ref('')
const statusFilter = ref('')
const filterOptions = ref<{ users: { id: number; name: string }[]; environments: { id: string; name: string }[] }>({
  users: [],
  environments: [],
})
const inlineEditingId = ref<number | null>(null)
const inlineName = ref('')
const inlineSaving = ref(false)
const detailVisible = ref(false)
const detailTab = ref<'overview' | 'native' | 'api' | 'rootCause'>('overview')
const selectedReport = ref<Report | null>(null)

/** 报告执行环境：未使用环境显示 -；环境已删除显示"（已删除）" */
const environmentLabel = (row: { environmentId?: string | null; environmentName?: string | null }) => {
  if (!row.environmentId && !row.environmentName) return '-'
  return row.environmentName || '（已删除）'
}
const formatDateTime = (d: string | undefined) => d ? formatDate(d, 'YYYY-MM-DD HH:mm:ss') : '-'
const formatDuration = (ms: number | undefined) => {
  if (!ms && ms !== 0) return '-'
  const totalSec = Math.round(ms / 1000)
  if (totalSec < 60) return `${totalSec}s`
  if (totalSec < 3600) return `${Math.floor(totalSec / 60)}m ${totalSec % 60}s`
  return `${Math.floor(totalSec / 3600)}h ${Math.floor((totalSec % 3600) / 60)}m`
}

const openReportDetail = (row: Report, tab: 'overview' | 'native' | 'api' | 'rootCause' = 'overview') => {
  selectedReport.value = row
  detailTab.value = tab
  detailVisible.value = true
}

const deleteReport = async (row: Report) => {
  if (!row.id) return
  if (!isTerminalReportStatus(row.status)) {
    ElMessage.warning('仅已结束的报告可以删除')
    return
  }
  try {
    await ElMessageBox.confirm(`确定删除报告"${row.name || row.id}"吗？`, '删除确认', { type: 'warning' })
    const ok = await reportStore.removeReport(row.id)
    if (!ok) return
    ElMessage.success('删除成功')
    await loadReports(false)
  } catch (e: any) {
    if (e !== 'cancel') ElMessage.error('删除失败')
  }
}

const startInlineRename = (row: Report) => {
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

const saveInlineRename = async (row: Report) => {
  if (inlineSaving.value || inlineEditingId.value !== row.id || !row.id) return
  const name = inlineName.value.trim()
  if (!name) {
    ElMessage.warning('报告名称不能为空')
    return
  }
  if (name === (row.name || '')) {
    cancelInlineRename()
    return
  }
  inlineSaving.value = true
  try {
    const updated = await renameReport(row.id, name)
    row.name = (updated as Report | undefined)?.name || name
    if (selectedReport.value?.id === row.id) {
      selectedReport.value = { ...selectedReport.value, name: row.name }
    }
    ElMessage.success('报告名称已修改')
    cancelInlineRename()
  } catch (e: any) {
    ElMessage.error(e?.response?.data?.error || '修改失败')
  } finally {
    inlineSaving.value = false
  }
}

const buildQuery = (page?: number, size?: number) => ({
  page: page ?? reportStore.page,
  size: size ?? reportStore.size,
  projectId: projectStore.currentProject?.id,
  directoryId: directoryId.value || undefined,
  environmentId: environmentId.value || undefined,
  executorId: executorId.value ?? undefined,
  triggerType: triggerType.value || undefined,
  status: statusFilter.value || undefined,
})

const loadReports = async (resetPage = false) => {
  if (resetPage) reportStore.page = 1
  await reportStore.fetchReports(buildQuery())
}

const onStepsReportFinished = () => {
  void reportStore.fetchReports(buildQuery())
}

const handleRefresh = () => {
  loadReports(true)
}

const onPageChange = (page: number) => {
  reportStore.fetchReports(buildQuery(page, reportStore.size))
}

const onSizeChange = (size: number) => {
  reportStore.page = 1
  reportStore.fetchReports(buildQuery(1, size))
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

/** 路由 query.reportId：从执行记录顶部报告名称跳转而来，自动打开对应报告详情 */
const openReportFromQuery = async () => {
  const raw = route.query.reportId
  const rawId = Array.isArray(raw) ? raw[0] : raw
  if (!rawId) return
  const reportId = Number(rawId)
  if (!Number.isFinite(reportId)) return
  const nextQuery = { ...route.query }
  delete nextQuery.reportId
  void router.replace({ path: route.path, query: nextQuery })
  try {
    const report = await getReportDetail(reportId)
    if (report?.id) openReportDetail(report, 'native')
  } catch (e: any) {
    ElMessage.error(e?.response?.data?.error || e?.message || '获取报告详情失败')
  }
}

watch(() => route.query.reportId, (id) => {
  if (id) void openReportFromQuery()
})

watch(() => projectStore.currentProject?.id, async id => {
  directoryId.value = ''
  environmentId.value = ''
  executorId.value = undefined
  directories.value = id ? await getCaseDirectories(id) : []
  await loadFilterOptions(id)
  handleRefresh()
})

onMounted(async () => {
  const id = projectStore.currentProject?.id
  if (id) directories.value = await getCaseDirectories(id)
  await loadFilterOptions(id)
  handleRefresh()
  await openReportFromQuery()
})
</script>

<style lang="scss" scoped>
// 页面卡片与首页同一套外观：1px 边框、无阴影；颜色全部引用设计变量
.reports-view { display: flex; flex-direction: column; gap: 16px; }
.page-toolbar {
  display: flex; justify-content: space-between; align-items: center; gap: 16px;
  background: var(--color-bg-card); padding: 18px 20px; border: 1px solid var(--color-border-lighter);
  border-radius: var(--border-radius-large);
}
.page-actions { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; }
.filter-select { width: 140px; }
.page-title { font-size: 18px; font-weight: 600; color: var(--color-text-primary); }
.page-subtitle { margin-top: 4px; font-size: 12px; color: var(--color-text-secondary); }
.report-panel { background: var(--color-bg-card); border: 1px solid var(--color-border-lighter); border-radius: var(--border-radius-large); padding: 18px; }
.directory-filter { width: 220px; }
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
</style>
