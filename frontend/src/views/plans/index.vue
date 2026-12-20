<template>
  <div class="plans-view">
    <div class="toolbar">
      <div class="toolbar-left">
        <span class="project-scope">
          <el-icon><Folder /></el-icon>
          当前项目：{{ currentProjectName }}
        </span>
      </div>
      <div class="toolbar-right">
        <el-button type="primary" @click="showCreateDialog">
          <el-icon><Plus /></el-icon>新建计划
        </el-button>
        <el-button @click="loadData"><el-icon><Refresh /></el-icon>刷新</el-button>
      </div>
    </div>

    <div v-loading="loading" class="plans-list">
      <div v-for="(group, projectName) in groupedPlans" :key="projectName" class="project-group">
        <div class="project-group-title">
          <el-icon><Folder /></el-icon>
          <span>{{ projectName }}</span>
          <el-tag size="small" type="info">{{ group.length }} 个计划</el-tag>
        </div>

        <div class="plan-rows">
          <div v-for="plan in group" :key="plan.id" class="plan-row">
            <div class="plan-info">
              <el-icon class="plan-icon"><List /></el-icon>
              <div class="plan-name-cell">
                <el-input
                  v-if="inlineEditingId === plan.id"
                  v-model="inlineName"
                  class="inline-name-input"
                  size="small"
                  maxlength="100"
                  :disabled="inlineSaving"
                  @click.stop
                  @keyup.enter="saveInlineRename(plan)"
                  @keyup.esc="cancelInlineRename"
                  @blur="saveInlineRename(plan)"
                />
                <template v-else>
                  <span class="plan-name" title="点击进入计划详情" @click="openDetail(plan)">{{ plan.name || '-' }}</span>
                  <el-button
                    class="name-edit-btn"
                    text
                    circle
                    size="small"
                    title="修改计划名称"
                    @click.stop="startInlineRename(plan)"
                  >
                    <el-icon><EditPen /></el-icon>
                  </el-button>
                </template>
              </div>
              <el-tag v-if="plan.status === 'ARCHIVED'" size="small" type="warning">已归档</el-tag>
              <el-tag size="small" type="info">{{ planCaseCounts[plan.id] ?? '-' }} 个用例</el-tag>
              <el-tag v-if="plan.executionConfig" size="small" type="success" effect="plain">已配置执行配置</el-tag>
            </div>
            <div class="plan-actions">
              <el-button
                text
                size="small"
                type="success"
                :disabled="executingId === plan.id"
                :loading="executingId === plan.id"
                @click="handleExecutePlan(plan)"
              >
                <el-icon><VideoPlay /></el-icon>{{ executingId === plan.id ? '执行中' : '执行' }}
              </el-button>
              <el-button text size="small" type="primary" @click="openDetail(plan)">编辑</el-button>
              <el-button text size="small" type="danger" @click="handleDelete(plan)">删除</el-button>
            </div>
          </div>
        </div>
      </div>

      <el-empty v-if="!Object.keys(groupedPlans).length && !loading" description="暂无测试计划">
        <el-button type="primary" @click="showCreateDialog">新建计划</el-button>
      </el-empty>
    </div>

    <el-dialog
      v-model="createDialogVisible"
      title="新建计划"
      width="820px"
      class="create-plan-dialog"
      :close-on-click-modal="false"
    >
      <el-form label-position="top">
        <el-form-item label="所属项目">
          <span class="project-fixed">{{ currentProjectName }}</span>
        </el-form-item>
        <el-form-item label="计划名称" required>
          <el-input v-model="form.name" placeholder="请输入计划名称" maxlength="100" />
        </el-form-item>
        <el-form-item label="计划描述">
          <el-input v-model="form.description" placeholder="可选描述" type="textarea" :rows="2" maxlength="512" />
        </el-form-item>
        <el-form-item label="选择用例">
          <div class="plan-case-transfer">
            <el-transfer
              v-model="form.caseIds"
              :data="caseTransferData"
              :titles="['可选用例', '已选用例']"
              filterable
              filter-placeholder="搜索用例"
            />
          </div>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="createDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="confirmCreate">确认</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { ref, computed, onMounted, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Refresh, Folder, List, EditPen, VideoPlay } from '@element-plus/icons-vue'
import { useProjectStore, usePlanStore, useCaseStore } from '@/stores'
import type { TestPlan } from '@/api/plans'

const router = useRouter()
const projectStore = useProjectStore()
const planStore = usePlanStore()
const caseStore = useCaseStore()

const currentProjectId = computed(() => projectStore.currentProject?.id || '')
const currentProjectName = computed(() => projectStore.currentProject?.name || '未选择项目')
const loading = ref(false)
const planCaseCounts = ref<Record<string, number>>({})
const executingId = ref<string | null>(null)

function safeArray<T>(arr: T[] | undefined | null): T[] {
  return Array.isArray(arr) ? arr : []
}

// 按项目分组的计划
const groupedPlans = computed(() => {
  try {
    const grouped: Record<string, TestPlan[]> = {}
    const allPlans = safeArray(planStore.plans)
    const allProjects = safeArray(projectStore.projects)
    const filtered = currentProjectId.value
      ? allPlans.filter(p => p.projectId === currentProjectId.value)
      : []
    filtered.forEach(p => {
      const projectName = allProjects.find(pr => pr.id === p.projectId)?.name || '未知项目'
      if (!grouped[projectName]) grouped[projectName] = []
      grouped[projectName].push(p)
    })
    return grouped
  } catch {
    return {}
  }
})

// 内联改名
const inlineEditingId = ref<string | null>(null)
const inlineName = ref('')
const inlineSaving = ref(false)

function startInlineRename(plan: TestPlan) {
  if (!plan.id) return
  inlineEditingId.value = plan.id
  inlineName.value = plan.name || ''
  requestAnimationFrame(() => {
    const input = document.querySelector('.inline-name-input input') as HTMLInputElement | null
    input?.focus()
    input?.select()
  })
}

function cancelInlineRename() {
  inlineEditingId.value = null
  inlineName.value = ''
}

async function saveInlineRename(plan: TestPlan) {
  if (inlineSaving.value || inlineEditingId.value !== plan.id || !plan.id) return
  const name = inlineName.value.trim()
  if (!name) {
    ElMessage.warning('计划名称不能为空')
    return
  }
  if (name === (plan.name || '')) {
    cancelInlineRename()
    return
  }
  inlineSaving.value = true
  try {
    await planStore.renamePlan(plan.id, name)
    ElMessage.success('计划名称已修改')
    cancelInlineRename()
  } catch (e: any) {
    ElMessage.error(e?.response?.data?.error || '修改失败')
  } finally {
    inlineSaving.value = false
  }
}

// 新建计划弹窗
const createDialogVisible = ref(false)
const form = ref({ name: '', projectId: '', description: '', caseIds: [] as string[] })
const saving = ref(false)

const caseTransferData = computed(() => {
  try {
    const allCases = safeArray(caseStore.cases as any[])
    const allProjects = safeArray(projectStore.projects)
    return allCases
      .filter((c: any) => {
        if (form.value.projectId) {
          const proj = allProjects.find(p => p.id === form.value.projectId)
          return !proj || (c as any).projectId === proj.id
        }
        return true
      })
      .map((c: any) => ({
        key: c.id,
        label: c.name || c.id,
        disabled: false,
      }))
  } catch {
    return []
  }
})

async function loadData() {
  loading.value = true
  try {
    await projectStore.fetchProjects().catch(() => {})
    const projectId = currentProjectId.value
    await Promise.all([
      projectId ? planStore.fetchPlans(projectId).catch(() => {}) : Promise.resolve(),
      caseStore.fetchCases().catch(() => {}),
    ])
    const allPlans = safeArray(planStore.plans)
    await Promise.all(allPlans.map(async plan => {
      try {
        const cases = await planStore.fetchPlanCases(plan.id)
        planCaseCounts.value[plan.id] = (cases || []).length
      } catch {
        planCaseCounts.value[plan.id] = 0
      }
    }))
  } catch {
    // 忽略
  } finally {
    loading.value = false
  }
}

onMounted(() => {
  loadData()
})

watch(currentProjectId, (id, prev) => {
  if (!id || id === prev) return
  planCaseCounts.value = {}
  inlineEditingId.value = null
  loadData()
})

function showCreateDialog() {
  form.value = { name: '', projectId: currentProjectId.value, description: '', caseIds: [] }
  createDialogVisible.value = true
}

async function confirmCreate() {
  if (!form.value.name.trim()) {
    ElMessage.warning('请输入计划名称')
    return
  }
  if (!form.value.projectId) {
    ElMessage.warning('请先在顶部导航栏选择当前项目')
    return
  }
  saving.value = true
  try {
    const created = await planStore.addPlan({
      name: form.value.name.trim(),
      projectId: form.value.projectId,
      description: form.value.description.trim(),
      caseIds: form.value.caseIds,
    })
    createDialogVisible.value = false
    ElMessage.success('计划创建成功')
    if (created?.id) {
      await router.push(`/plans/${created.id}`)
    } else {
      await loadData()
    }
  } catch (e: any) {
    ElMessage.error(e?.response?.data?.error || '创建失败')
  } finally {
    saving.value = false
  }
}

function openDetail(plan: TestPlan) {
  if (!plan.id) return
  router.push(`/plans/${plan.id}`)
}

async function handleDelete(plan: TestPlan) {
  try {
    await ElMessageBox.confirm(`确定删除计划"${plan.name}"吗？`, '删除确认', { type: 'warning' })
    await planStore.removePlan(plan.id)
    delete planCaseCounts.value[plan.id]
    ElMessage.success('计划已删除')
  } catch (e: any) {
    if (e !== 'cancel') ElMessage.error(e?.response?.data?.error || '删除失败')
  }
}

async function handleExecutePlan(plan: TestPlan) {
  const caseCount = planCaseCounts.value[plan.id] ?? 0
  if (caseCount === 0) {
    ElMessage.warning(`"${plan.name}" 中没有用例，无法执行`)
    return
  }
  executingId.value = plan.id
  try {
    const result = await planStore.runPlan(plan.id)
    if (result?.planReportId) {
      ElMessage.success(`已提交 ${result.totalCases} 个用例执行`)
      await router.push({ path: '/reports/plans', query: { planReportId: String(result.planReportId) } })
    } else {
      ElMessage.error('提交执行失败')
    }
  } finally {
    executingId.value = null
  }
}
</script>

<style lang="scss" scoped>
.plans-view {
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
  .plans-list {
    .project-group {
      margin-bottom: 16px; border: 1px solid var(--color-border-lighter); border-radius: var(--border-radius-large); overflow: hidden; background: var(--color-bg-card);
      .project-group-title {
        display: flex; align-items: center; gap: 8px;
        padding: 12px 16px; background: var(--color-bg-page);
        font-weight: 600; color: var(--color-text-primary);
        .el-icon { color: var(--color-text-secondary); font-size: 18px; }
      }
      .plan-rows { display: flex; flex-direction: column; }
      .plan-row {
        display: flex; align-items: center; justify-content: space-between; gap: 12px;
        padding: 10px 16px; border-bottom: 1px solid var(--color-border-lighter);
        transition: background-color 0.15s;
        &:last-child { border-bottom: none; }
        &:hover { background: var(--color-bg-hover); }
      }
      .plan-info {
        display: flex; align-items: center; flex-wrap: wrap; gap: 8px; min-width: 0;
        .plan-icon { color: var(--color-text-secondary); font-size: 16px; }
      }
      .plan-name-cell { display: flex; align-items: center; gap: 4px; min-width: 0; }
      .plan-name {
        font-weight: 500; color: var(--color-text-primary); cursor: pointer;
        overflow: hidden; text-overflow: ellipsis; white-space: nowrap; max-width: 420px;
        &:hover { color: var(--el-color-primary); }
      }
      .name-edit-btn { flex-shrink: 0; opacity: 0.45; color: var(--color-text-secondary); transition: opacity 0.15s; }
      .name-edit-btn:hover, .name-edit-btn:focus-visible { opacity: 1; }
      .inline-name-input { width: 240px; max-width: 100%; }
      .plan-actions { display: flex; gap: 4px; flex-shrink: 0; }
    }
  }
  .project-fixed { font-size: 14px; color: var(--color-text-primary); }
}
.plan-case-transfer {
  width: 100%;
  :deep(.el-transfer) { display: flex; align-items: center; justify-content: center; gap: 4px; }
  :deep(.el-transfer-panel) { width: 300px; }
  :deep(.el-transfer__buttons) { padding: 0 16px; flex: 0 0 auto; }
}
</style>
