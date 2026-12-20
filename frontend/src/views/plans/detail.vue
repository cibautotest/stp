<template>
  <div v-loading="loading" class="plan-detail-view">
    <div class="page-toolbar">
      <div class="toolbar-left">
        <el-button class="back-btn" @click="router.push('/plans')">
          <el-icon><ArrowLeft /></el-icon>返回
        </el-button>
        <div>
          <div class="page-title">测试计划详情</div>
          <div class="page-subtitle">{{ projectName || '测试计划' }}</div>
        </div>
      </div>
      <div class="toolbar-right">
        <el-button type="primary" :loading="executing" @click="handleExecute">
          <el-icon><VideoPlay /></el-icon>执行
        </el-button>
      </div>
    </div>

    <el-tabs v-if="overview" v-model="activeTab" class="plan-tabs">
      <el-tab-pane label="测试计划概览" name="overview">
        <section class="overview-card">
          <div class="section-head">
            <span>基本信息</span>
          </div>
          <div class="field-row">
            <span class="field-label">计划名称</span>
            <div class="field-value plan-name-row">
              <el-input
                v-if="editingName"
                ref="nameInputRef"
                v-model="nameDraft"
                size="small"
                class="name-input"
                maxlength="100"
                :disabled="nameSaving"
                @keyup.enter="saveName"
                @keyup.esc="cancelName"
                @blur="saveName"
              />
              <template v-else>
                <span class="plan-name-text">{{ plan?.name || '-' }}</span>
                <el-button text circle size="small" title="修改计划名称" class="name-edit-btn" @click="startEditName">
                  <el-icon><EditPen /></el-icon>
                </el-button>
              </template>
            </div>
          </div>
          <div class="field-row field-row-desc">
            <span class="field-label">计划描述</span>
            <div class="field-value desc-value">
              <template v-if="editingDesc">
                <el-input
                  v-model="descDraft"
                  type="textarea"
                  :rows="2"
                  maxlength="512"
                  show-word-limit
                  :disabled="descSaving"
                />
                <div class="desc-actions">
                  <el-button size="small" :disabled="descSaving" @click="cancelDesc">取消</el-button>
                  <el-button type="primary" size="small" :loading="descSaving" @click="saveDesc">保存</el-button>
                </div>
              </template>
              <template v-else>
                <span class="desc-text">{{ plan?.description || '暂无描述' }}</span>
                <el-button text circle size="small" title="修改计划描述" class="name-edit-btn" @click="startEditDesc">
                  <el-icon><EditPen /></el-icon>
                </el-button>
              </template>
            </div>
          </div>
          <div class="meta-grid">
            <div class="meta-item">
              <span>创建人</span>
              <strong>{{ overview.createdByName || '-' }}</strong>
            </div>
            <div class="meta-item">
              <span>创建时间</span>
              <strong>{{ formatDateTime(plan?.createdAt) }}</strong>
            </div>
            <div class="meta-item">
              <span>更新时间</span>
              <strong>{{ formatDateTime(plan?.updatedAt) }}</strong>
            </div>
            <div class="meta-item">
              <span>关联用例数</span>
              <strong>{{ overview.caseCount ?? 0 }}</strong>
            </div>
            <div class="meta-item">
              <span>上次执行时间</span>
              <strong>{{ formatDateTime(overview.lastReport?.startedAt) }}</strong>
            </div>
            <div class="meta-item">
              <span>上次执行结果</span>
              <strong v-if="overview.lastReport">
                成功 {{ overview.lastReport.successCount ?? 0 }} / 失败 {{ overview.lastReport.failedCount ?? 0 }}
                <el-tag :type="planReportStatusTagType(overview.lastReport.status)" size="small" class="result-tag">
                  {{ planReportStatusLabel(overview.lastReport.status) }}
                </el-tag>
              </strong>
              <strong v-else class="muted">暂无执行记录</strong>
            </div>
            <div class="meta-item">
              <span>上次报告</span>
              <strong>
                <el-link v-if="overview.lastReport?.id" type="primary" @click="openLastReport">查看报告</el-link>
                <span v-else class="muted">暂无执行记录</span>
              </strong>
            </div>
          </div>
        </section>

        <section class="overview-card">
          <div class="section-head">
            <span>执行配置</span>
            <div class="section-actions">
              <el-button v-if="plan?.executionConfig" size="small" type="warning" plain @click="clearExecutionConfig">清除配置</el-button>
              <el-button size="small" type="primary" plain @click="openConfigDialog">执行配置</el-button>
            </div>
          </div>
          <div v-if="!plan?.executionConfig" class="empty-tip">暂未配置执行配置，执行时沿用各用例自己的执行配置</div>
          <div v-else class="meta-grid config-grid">
            <div v-for="item in configSummary" :key="item.label" class="meta-item">
              <span>{{ item.label }}</span>
              <strong>{{ item.value }}</strong>
            </div>
          </div>
        </section>
      </el-tab-pane>

      <el-tab-pane label="关联测试用例" name="cases">
        <div class="cases-workspace">
          <aside class="directory-panel">
            <div class="directory-head">用例目录</div>
            <el-tree
              :data="directoryTreeData"
              node-key="id"
              :props="{ label: 'name', children: 'children' }"
              default-expand-all
              highlight-current
              :current-node-key="selectedDirectoryId || '__all__'"
              @node-click="onDirClick"
            />
          </aside>
          <section class="cases-panel">
            <div class="cases-toolbar">
              <div class="cases-toolbar-left">
                <span class="current-dir">{{ selectedDirectoryId ? directoryName(selectedDirectoryId) : '全部目录' }}</span>
                <el-input
                  v-model="keyword"
                  class="search-input"
                  placeholder="按用例名称搜索"
                  clearable
                  :prefix-icon="Search"
                  @input="onKeywordInput"
                  @clear="onKeywordClear"
                />
              </div>
              <el-button type="primary" @click="openAssociateDialog">
                <el-icon><Plus /></el-icon>关联用例
              </el-button>
            </div>
            <el-table v-loading="associatedLoading" :data="associatedCases" stripe>
              <el-table-column prop="name" label="用例名称" min-width="200" show-overflow-tooltip>
                <template #default="{ row }">
                  <el-link type="primary" @click="router.push(`/detail/${row.id}`)">{{ row.name || row.id }}</el-link>
                </template>
              </el-table-column>
              <el-table-column label="所属目录" min-width="150" show-overflow-tooltip>
                <template #default="{ row }">{{ directoryName(row.directoryId) }}</template>
              </el-table-column>
              <el-table-column label="状态" width="100" align="center">
                <template #default="{ row }">
                  <el-tag :type="caseStatusTagType(row.status)" size="small">{{ caseStatusLabel(row.status) }}</el-tag>
                </template>
              </el-table-column>
              <el-table-column label="创建时间" width="176" align="center">
                <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
              </el-table-column>
              <el-table-column label="操作" width="100" align="center" fixed="right">
                <template #default="{ row }">
                  <el-button type="danger" link size="small" @click="handleRemoveCase(row)">移除</el-button>
                </template>
              </el-table-column>
            </el-table>
            <div v-if="associatedTotal > 0" class="pagination-wrap">
              <el-pagination
                v-model:current-page="associatedPage"
                v-model:page-size="associatedSize"
                :page-sizes="[10, 20, 50]"
                :total="associatedTotal"
                layout="total, sizes, prev, pager, next"
                background
                @current-change="onAssociatedPageChange"
                @size-change="onAssociatedSizeChange"
              />
            </div>
            <el-empty v-if="!associatedLoading && associatedCases.length === 0" description="暂未关联测试用例" />
          </section>
        </div>
      </el-tab-pane>
    </el-tabs>

    <el-dialog v-model="associateVisible" title="关联测试用例" width="980px" class="associate-dialog" :close-on-click-modal="false">
      <div class="associate-workspace">
        <aside class="directory-panel">
          <div class="directory-head">用例目录</div>
          <el-tree
            :data="directoryTreeData"
            node-key="id"
            :props="{ label: 'name', children: 'children' }"
            default-expand-all
            highlight-current
            :current-node-key="availableDirectoryId || '__all__'"
            @node-click="onAvailableDirClick"
          />
        </aside>
        <section class="available-panel">
          <div class="cases-toolbar">
            <div class="cases-toolbar-left">
              <span class="current-dir">{{ availableDirectoryId ? directoryName(availableDirectoryId) : '全部目录' }}</span>
              <el-input
                v-model="availableKeyword"
                class="search-input"
                placeholder="按用例名称搜索"
                clearable
                :prefix-icon="Search"
                @input="onAvailableKeywordInput"
                @clear="onAvailableKeywordClear"
              />
            </div>
            <span class="selected-count">已选 {{ associateSelection.length }} 个</span>
          </div>
          <el-table
            ref="associateTableRef"
            v-loading="availableLoading"
            :data="availableCases"
            row-key="id"
            stripe
            height="420"
            @selection-change="onAssociateSelectionChange"
          >
            <el-table-column type="selection" width="48" reserve-selection />
            <el-table-column prop="name" label="用例名称" min-width="200" show-overflow-tooltip />
            <el-table-column label="所属目录" min-width="140" show-overflow-tooltip>
              <template #default="{ row }">{{ directoryName(row.directoryId) }}</template>
            </el-table-column>
            <el-table-column label="状态" width="90" align="center">
              <template #default="{ row }">
                <el-tag :type="caseStatusTagType(row.status)" size="small">{{ caseStatusLabel(row.status) }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="创建时间" width="170" align="center">
              <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
            </el-table-column>
          </el-table>
          <div v-if="availableTotal > 0" class="pagination-wrap">
            <el-pagination
              v-model:current-page="availablePage"
              v-model:page-size="availableSize"
              :page-sizes="[10, 20, 50]"
              :total="availableTotal"
              layout="total, sizes, prev, pager, next"
              background
              @current-change="onAvailablePageChange"
              @size-change="onAvailableSizeChange"
            />
          </div>
          <el-empty v-if="!availableLoading && availableCases.length === 0" description="没有可关联的用例" :image-size="64" />
        </section>
      </div>
      <template #footer>
        <el-button @click="associateVisible = false">取消</el-button>
        <el-button
          type="primary"
          :loading="addingCases"
          :disabled="associateSelection.length === 0"
          @click="confirmAssociate"
        >
          确认关联 ({{ associateSelection.length }})
        </el-button>
      </template>
    </el-dialog>

    <ExecuteConfirmDialog
      v-model="planConfigVisible"
      config-mode
      config-scope="plan"
      :case-id="plan?.id || ''"
      :case-name="plan?.name || ''"
      :project-id="plan?.projectId || ''"
      :environment-id="null"
      :environments="environments"
      :selected-environment-id="effectivePlanConfig.environmentId || ''"
      :execution-concurrency="effectivePlanConfig.executionConcurrency || 'SERIAL'"
      :texts="planConfigTexts"
      :login-methods="loginMethods"
      :selected-login-method-id="effectivePlanConfig.loginMethodId"
      :execution-mode="effectivePlanConfig.executionMode"
      :headless="effectivePlanConfig.headless"
      :deep-locate="effectivePlanConfig.deepLocate"
      :replanning-cycle-limit="effectivePlanConfig.replanningCycleLimit"
      :dispatch-mode="effectivePlanConfig.dispatchMode"
      :param-overrides="effectivePlanConfig.params"
      :yaml-available="true"
      :code-mode-available="true"
      @confirm="savePlanExecutionConfig"
    />
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { ArrowLeft, EditPen, Plus, Search, VideoPlay } from '@element-plus/icons-vue'
import { useAuthStore, usePlanStore, useProjectStore } from '@/stores'
import ExecuteConfirmDialog, { type ExecuteConfirmPayload } from '@/components/common/ExecuteConfirmDialog.vue'
import {
  getPlanCasesPaged,
  getPlanOverview,
  getPlanUnassociatedCases,
  updatePlanExecutionConfig,
  updatePlanInfo,
  type PlanOverview,
} from '@/api/plans'
import { getCaseDirectories, getLoginMethods, type CaseDirectory, type LoginMethod } from '@/api/cases'
import { getEnvironments } from '@/api/environments'
import { parseCaseExecutionConfig, serializeCaseExecutionConfig } from '@/utils/caseExecutionConfig'
import { formatDate } from '@/utils'
import { planReportStatusLabel, planReportStatusTagType } from '@/utils/reportStatus'
import type { CaseExecutionConfig, TestCase } from '@/types'

const route = useRoute()
const router = useRouter()
const planStore = usePlanStore()
const authStore = useAuthStore()
const projectStore = useProjectStore()

const planId = computed(() => String(route.params.id || ''))
const loading = ref(false)
const activeTab = ref<'overview' | 'cases'>('overview')
const overview = ref<PlanOverview | null>(null)
const plan = computed(() => overview.value?.plan || null)

const directories = ref<CaseDirectory[]>([])
const loginMethods = ref<LoginMethod[]>([])
const environments = ref<{ id: string; name: string }[]>([])
const projectName = computed(() => {
  const projectId = plan.value?.projectId
  return projectId ? (projectStore.projects.find(project => project.id === projectId)?.name || '') : ''
})

const editingName = ref(false)
const nameDraft = ref('')
const nameSaving = ref(false)
const nameInputRef = ref<any>(null)
const editingDesc = ref(false)
const descDraft = ref('')
const descSaving = ref(false)
const executing = ref(false)

// 执行配置
const planConfigVisible = ref(false)
const planConfigTexts = ref<string[]>([])
const hasUserExecuteServiceUrl = computed(() => !!authStore.user?.executeServiceUrl?.trim())
const effectivePlanConfig = computed<CaseExecutionConfig>(() =>
  parseCaseExecutionConfig(overview.value?.plan?.executionConfig, hasUserExecuteServiceUrl.value))

const configSummary = computed(() => {
  const cfg = effectivePlanConfig.value
  const envName = cfg.environmentId
    ? (environments.value.find(e => e.id === cfg.environmentId)?.name || '（已删除）')
    : '跟随用例环境'
  const loginName = cfg.loginMethodId
    ? (loginMethods.value.find(m => m.id === cfg.loginMethodId)?.name || '（已删除）')
    : '不登录 / 默认'
  const modeLabel = ({ NLP: '自然语言执行', YAML: 'YAML 脚本执行', CODE: '代码脚本执行' } as Record<string, string>)[cfg.executionMode] || cfg.executionMode
  return [
    { label: '执行方式', value: modeLabel },
    { label: '执行并发', value: cfg.executionConcurrency === 'PARALLEL' ? '并行执行' : '串行执行' },
    { label: '执行环境', value: envName },
    { label: '登录账户', value: loginName },
    { label: '浏览器', value: cfg.headless ? '无头' : '有头' },
    { label: '深度定位', value: cfg.deepLocate ? '开启' : '关闭' },
    { label: '重规划上限', value: cfg.replanningCycleLimit ? String(cfg.replanningCycleLimit) : '默认' },
    { label: '调度模式', value: cfg.dispatchMode === 'LOCAL' ? '本地执行机' : '平台节点' },
  ]
})

const directoryTreeData = computed(() => {
  const roots: any[] = []
  const nodes = new Map<string, { id: string; name: string; children: any[] }>()
  directories.value.forEach(dir => nodes.set(dir.id, { id: dir.id, name: dir.name, children: [] }))
  directories.value.forEach(dir => {
    const node = nodes.get(dir.id)!
    if (dir.parentId && nodes.has(dir.parentId)) nodes.get(dir.parentId)!.children.push(node)
    else roots.push(node)
  })
  return [{ id: '__all__', name: '全部目录', children: roots }]
})

const directoryMap = computed<Record<string, string>>(() => {
  const map: Record<string, string> = {}
  directories.value.forEach(dir => { map[dir.id] = dir.name })
  return map
})
const directoryName = (id?: string | null) => {
  if (!id) return '未分组'
  return directoryMap.value[id] || '未分组'
}

const formatDateTime = (value?: string | null) => (value ? formatDate(value, 'YYYY-MM-DD HH:mm:ss') : '-')
const caseStatusTagType = (status?: string) =>
  ({ SUCCESS: 'success', FAILED: 'danger', RUNNING: 'warning', PENDING: 'info' } as Record<string, string>)[status || ''] || 'info'
const caseStatusLabel = (status?: string) =>
  ({ SUCCESS: '成功', FAILED: '失败', RUNNING: '执行中', PENDING: '未执行' } as Record<string, string>)[status || ''] || status || '-'

// 已关联用例
const selectedDirectoryId = ref('')
const keyword = ref('')
const associatedCases = ref<TestCase[]>([])
const associatedTotal = ref(0)
const associatedPage = ref(1)
const associatedSize = ref(10)
const associatedLoading = ref(false)
let keywordTimer: ReturnType<typeof setTimeout> | null = null

async function loadOverview() {
  overview.value = await getPlanOverview(planId.value)
}

async function loadDirectoriesAndOptions() {
  const projectId = plan.value?.projectId
  if (!projectId) return
  const [dirs, methods, envs] = await Promise.all([
    getCaseDirectories(projectId).catch(() => []),
    getLoginMethods(projectId).catch(() => []),
    getEnvironments(projectId).catch(() => []),
  ])
  directories.value = dirs || []
  loginMethods.value = methods || []
  environments.value = (envs || []).map(env => ({ id: env.id, name: env.name }))
}

async function loadAssociatedCases() {
  if (!planId.value) return
  associatedLoading.value = true
  try {
    const res = await getPlanCasesPaged(planId.value, {
      page: associatedPage.value,
      size: associatedSize.value,
      directoryId: selectedDirectoryId.value || undefined,
      keyword: keyword.value.trim() || undefined,
    })
    associatedCases.value = res.items || []
    associatedTotal.value = res.total || 0
  } catch (e: any) {
    associatedCases.value = []
    associatedTotal.value = 0
    ElMessage.error(e?.response?.data?.error || '获取关联用例失败')
  } finally {
    associatedLoading.value = false
  }
}

async function loadPage() {
  loading.value = true
  try {
    await projectStore.fetchProjects().catch(() => {})
    await loadOverview()
    if (!overview.value) {
      ElMessage.error('测试计划不存在')
      router.replace('/plans')
      return
    }
    await loadDirectoriesAndOptions()
    await loadAssociatedCases()
  } catch (e: any) {
    ElMessage.error(e?.response?.data?.error || e?.message || '加载测试计划失败')
  } finally {
    loading.value = false
  }
}

onMounted(loadPage)
watch(planId, (id, prev) => {
  if (!id || id === prev) return
  selectedDirectoryId.value = ''
  keyword.value = ''
  associatedPage.value = 1
  void loadPage()
})

onBeforeUnmount(() => {
  if (keywordTimer) clearTimeout(keywordTimer)
})

function onDirClick(node: any) {
  selectedDirectoryId.value = node?.id === '__all__' ? '' : (node?.id || '')
  associatedPage.value = 1
  void loadAssociatedCases()
}

function onKeywordInput() {
  if (keywordTimer) clearTimeout(keywordTimer)
  keywordTimer = setTimeout(() => {
    associatedPage.value = 1
    void loadAssociatedCases()
  }, 300)
}

function onKeywordClear() {
  keyword.value = ''
  associatedPage.value = 1
  void loadAssociatedCases()
}

function onAssociatedPageChange(page: number) {
  associatedPage.value = page
  void loadAssociatedCases()
}

function onAssociatedSizeChange(size: number) {
  associatedSize.value = size
  associatedPage.value = 1
  void loadAssociatedCases()
}

// 名称内联编辑
function startEditName() {
  if (!plan.value) return
  nameDraft.value = plan.value.name || ''
  editingName.value = true
  nextTick(() => {
    const input = nameInputRef.value?.input || nameInputRef.value?.$el?.querySelector?.('input')
    input?.focus()
    input?.select?.()
  })
}

function cancelName() {
  editingName.value = false
  nameDraft.value = ''
}

async function saveName() {
  if (!editingName.value || nameSaving.value) return
  const value = nameDraft.value.trim()
  if (!value) {
    ElMessage.warning('计划名称不能为空')
    return
  }
  if (value === (plan.value?.name || '')) {
    cancelName()
    return
  }
  nameSaving.value = true
  try {
    const updated = await updatePlanInfo(planId.value, { name: value })
    if (overview.value && updated) {
      overview.value = { ...overview.value, plan: { ...overview.value.plan, ...updated } }
    }
    ElMessage.success('计划名称已修改')
    cancelName()
  } catch (e: any) {
    ElMessage.error(e?.response?.data?.error || '修改失败')
  } finally {
    nameSaving.value = false
  }
}

// 描述内联编辑
function startEditDesc() {
  descDraft.value = plan.value?.description || ''
  editingDesc.value = true
}

function cancelDesc() {
  editingDesc.value = false
  descDraft.value = ''
}

async function saveDesc() {
  if (descSaving.value) return
  const value = descDraft.value.trim()
  if (value === (plan.value?.description || '')) {
    cancelDesc()
    return
  }
  descSaving.value = true
  try {
    const updated = await updatePlanInfo(planId.value, { description: value })
    if (overview.value && updated) {
      overview.value = { ...overview.value, plan: { ...overview.value.plan, ...updated } }
    }
    ElMessage.success('计划描述已修改')
    cancelDesc()
  } catch (e: any) {
    ElMessage.error(e?.response?.data?.error || '修改失败')
  } finally {
    descSaving.value = false
  }
}

// 执行计划
async function handleExecute() {
  if (!overview.value) return
  if ((overview.value.caseCount || 0) === 0) {
    ElMessage.warning(`"${plan.value?.name || ''}" 中没有用例，无法执行`)
    return
  }
  executing.value = true
  try {
    const result = await planStore.runPlan(planId.value)
    if (result?.planReportId) {
      await router.push({ path: '/reports/plans', query: { planReportId: String(result.planReportId) } })
    } else {
      ElMessage.error('提交执行失败')
    }
  } finally {
    executing.value = false
  }
}

function openLastReport() {
  const reportId = overview.value?.lastReport?.id
  if (!reportId) return
  void router.push({ path: '/reports/plans', query: { planReportId: String(reportId) } })
}

// 执行配置
async function openConfigDialog() {
  planConfigVisible.value = true
  try {
    const cases = await planStore.fetchPlanCases(planId.value)
    const texts: string[] = []
    for (const item of cases as TestCase[]) {
      for (const value of [item.nlp, item.yamlFlow, item.url, item.script]) {
        if (typeof value === 'string' && value) texts.push(value)
      }
    }
    planConfigTexts.value = texts
  } catch {
    planConfigTexts.value = []
  }
}

async function savePlanExecutionConfig(payload: ExecuteConfirmPayload) {
  if (!plan.value?.id) {
    ElMessage.warning('缺少计划 ID')
    return
  }
  const current = effectivePlanConfig.value
  const config: CaseExecutionConfig = {
    dispatchMode: payload.dispatchMode || current.dispatchMode,
    loginMethodId: payload.loginMethodId ?? current.loginMethodId,
    executionMode: payload.executionMode,
    headless: payload.headless,
    deepLocate: payload.deepLocate === true,
    replanningCycleLimit: payload.replanningCycleLimit ?? null,
    params: payload.params || {},
    environmentId: payload.environmentId || undefined,
    executionConcurrency: payload.executionConcurrency === 'PARALLEL' ? 'PARALLEL' : 'SERIAL',
  }
  try {
    await updatePlanExecutionConfig(plan.value.id, serializeCaseExecutionConfig(config))
    ElMessage.success('计划执行配置已保存')
    await loadOverview()
  } catch (e: any) {
    ElMessage.error(e?.response?.data?.error || e?.message || '保存计划执行配置失败')
  }
}

async function clearExecutionConfig() {
  if (!plan.value?.id) return
  try {
    await ElMessageBox.confirm(
      `确定清除计划"${plan.value.name}"的执行配置吗？清除后执行计划将沿用各用例自己的执行配置。`,
      '清除配置',
      { type: 'warning' },
    )
    await updatePlanExecutionConfig(plan.value.id, '')
    ElMessage.success('计划执行配置已清除')
    await loadOverview()
  } catch (e: any) {
    if (e !== 'cancel') ElMessage.error(e?.response?.data?.error || '清除失败')
  }
}

// 移除已关联用例
async function handleRemoveCase(row: TestCase) {
  try {
    await ElMessageBox.confirm(`确定将用例"${row.name || row.id}"移出该计划吗？`, '移除用例', { type: 'warning' })
    await planStore.removeCase(planId.value, String(row.id || ''))
    ElMessage.success('已移除')
    await Promise.all([loadAssociatedCases(), loadOverview()])
  } catch (e: any) {
    if (e !== 'cancel') ElMessage.error(e?.response?.data?.error || '移除失败')
  }
}

// 关联用例弹窗（未关联用例分页多选）
const associateVisible = ref(false)
const associateTableRef = ref<any>(null)
const associateSelection = ref<TestCase[]>([])
const availableDirectoryId = ref('')
const availableKeyword = ref('')
const availableCases = ref<TestCase[]>([])
const availableTotal = ref(0)
const availablePage = ref(1)
const availableSize = ref(10)
const availableLoading = ref(false)
const addingCases = ref(false)
let availableKeywordTimer: ReturnType<typeof setTimeout> | null = null

async function loadAvailableCases() {
  if (!planId.value) return
  availableLoading.value = true
  try {
    const res = await getPlanUnassociatedCases(planId.value, {
      page: availablePage.value,
      size: availableSize.value,
      directoryId: availableDirectoryId.value || undefined,
      keyword: availableKeyword.value.trim() || undefined,
    })
    availableCases.value = res.items || []
    availableTotal.value = res.total || 0
  } catch (e: any) {
    availableCases.value = []
    availableTotal.value = 0
    ElMessage.error(e?.response?.data?.error || '获取可关联用例失败')
  } finally {
    availableLoading.value = false
  }
}

function openAssociateDialog() {
  availableDirectoryId.value = ''
  availableKeyword.value = ''
  availablePage.value = 1
  associateSelection.value = []
  associateVisible.value = true
  nextTick(() => {
    associateTableRef.value?.clearSelection?.()
    void loadAvailableCases()
  })
}

function onAvailableDirClick(node: any) {
  availableDirectoryId.value = node?.id === '__all__' ? '' : (node?.id || '')
  availablePage.value = 1
  void loadAvailableCases()
}

function onAvailableKeywordInput() {
  if (availableKeywordTimer) clearTimeout(availableKeywordTimer)
  availableKeywordTimer = setTimeout(() => {
    availablePage.value = 1
    void loadAvailableCases()
  }, 300)
}

function onAvailableKeywordClear() {
  availableKeyword.value = ''
  availablePage.value = 1
  void loadAvailableCases()
}

function onAvailablePageChange(page: number) {
  availablePage.value = page
  void loadAvailableCases()
}

function onAvailableSizeChange(size: number) {
  availableSize.value = size
  availablePage.value = 1
  void loadAvailableCases()
}

function onAssociateSelectionChange(rows: TestCase[]) {
  associateSelection.value = rows
}

async function confirmAssociate() {
  const ids = Array.from(new Set(associateSelection.value.map(row => row.id).filter((id): id is string => !!id)))
  if (ids.length === 0) {
    ElMessage.warning('请选择要关联的用例')
    return
  }
  addingCases.value = true
  try {
    await planStore.addCases(planId.value, ids)
    ElMessage.success(`已关联 ${ids.length} 个用例`)
    associateVisible.value = false
    associatedPage.value = 1
    await Promise.all([loadAssociatedCases(), loadOverview()])
  } catch (e: any) {
    ElMessage.error(e?.response?.data?.error || '关联失败')
  } finally {
    addingCases.value = false
  }
}

onBeforeUnmount(() => {
  if (availableKeywordTimer) clearTimeout(availableKeywordTimer)
})
</script>

<style lang="scss" scoped>
.plan-detail-view {
  display: flex;
  flex-direction: column;
  gap: 16px;
}
.page-toolbar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 16px;
  background: var(--color-bg-card);
  padding: 16px 20px;
  border: 1px solid var(--color-border-lighter);
  border-radius: var(--border-radius-large);
  .toolbar-left { display: flex; align-items: center; gap: 14px; }
  .toolbar-right { display: flex; align-items: center; gap: 10px; }
}
.page-title { font-size: 18px; font-weight: 600; color: var(--color-text-primary); }
.page-subtitle { margin-top: 4px; font-size: 12px; color: var(--color-text-secondary); }
.plan-tabs {
  :deep(.el-tabs__header) { margin-bottom: 12px; }
}
.overview-card {
  background: var(--color-bg-card);
  border: 1px solid var(--color-border-lighter);
  border-radius: var(--border-radius-large);
  padding: 18px 20px;
  margin-bottom: 16px;
}
.section-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  font-size: 15px;
  font-weight: 600;
  color: var(--color-text-primary);
  margin-bottom: 14px;
  .section-actions { display: flex; gap: 8px; }
}
.field-row {
  display: flex;
  align-items: center;
  gap: 14px;
  padding: 8px 0;
  .field-label { width: 84px; flex: 0 0 auto; font-size: 13px; color: var(--color-text-secondary); }
  .field-value { flex: 1; min-width: 0; display: flex; align-items: center; gap: 6px; }
}
.field-row-desc {
  align-items: flex-start;
  .desc-value { flex-direction: column; align-items: flex-start; gap: 8px; }
  .desc-actions { display: flex; gap: 8px; }
}
.plan-name-text { font-size: 16px; font-weight: 600; color: var(--color-text-primary); }
.desc-text { font-size: 13px; color: var(--color-text-regular); white-space: pre-wrap; }
.name-input { width: 320px; max-width: 100%; }
.name-edit-btn {
  flex-shrink: 0;
  opacity: 0.45;
  color: var(--color-text-secondary);
  transition: opacity 0.15s;
  &:hover, &:focus-visible { opacity: 1; }
}
.meta-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(220px, 1fr));
  gap: 12px;
  margin-top: 12px;
}
.meta-item {
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: 12px 14px;
  background: var(--el-fill-color-lighter);
  border: 1px solid var(--color-border-lighter);
  border-radius: var(--border-radius-base);
  span { font-size: 12px; color: var(--color-text-secondary); }
  strong { font-size: 14px; font-weight: 600; color: var(--color-text-primary); }
  .result-tag { margin-left: 6px; }
}
.muted { font-size: 12px !important; color: var(--color-text-secondary) !important; font-weight: 400 !important; }
.empty-tip { font-size: 13px; color: var(--color-text-secondary); padding: 6px 0; }
.cases-workspace {
  display: grid;
  grid-template-columns: 260px minmax(0, 1fr);
  gap: 16px;
  min-height: 560px;
  background: var(--color-bg-card);
  border: 1px solid var(--color-border-lighter);
  border-radius: var(--border-radius-large);
  padding: 16px;
}
.directory-panel {
  border-right: 1px solid var(--color-border-lighter);
  padding-right: 12px;
  min-width: 0;
  .directory-head { font-size: 13px; font-weight: 600; color: var(--color-text-primary); margin-bottom: 10px; }
}
.cases-panel, .available-panel { min-width: 0; display: flex; flex-direction: column; gap: 12px; }
.cases-toolbar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 12px;
  .cases-toolbar-left { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; }
  .current-dir { font-size: 13px; color: var(--color-text-secondary); }
  .search-input { width: 240px; }
  .selected-count { font-size: 13px; font-weight: 600; color: var(--el-color-primary); }
}
.pagination-wrap { display: flex; justify-content: center; padding: 12px 0 4px; }
.associate-workspace {
  display: grid;
  grid-template-columns: 220px minmax(0, 1fr);
  gap: 16px;
}
.associate-dialog {
  .directory-panel { border-right: 1px solid var(--color-border-lighter); }
}
</style>
