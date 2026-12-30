<template>
  <div class="step-groups-view">
    <div class="sg-toolbar">
      <el-select v-model="projectId" placeholder="选择项目" class="sg-project" @change="load">
        <el-option v-for="p in projectStore.projects" :key="p.id" :label="p.name" :value="p.id" />
      </el-select>
      <el-button type="primary" :disabled="!projectId" @click="openCreate">＋ 新建步骤组</el-button>
      <el-button :disabled="!projectId" @click="load">刷新</el-button>
      <div class="sg-spacer"></div>
      <span class="sg-hint">项目级可复用步骤片段 · ref 步执行时展开最新版</span>
    </div>

    <el-table :data="groups" v-loading="loading" class="sg-table" empty-text="该项目暂无步骤组资产">
      <el-table-column prop="name" label="名称" min-width="180" />
      <el-table-column prop="description" label="描述" min-width="220" show-overflow-tooltip />
      <el-table-column label="步骤数" width="90">
        <template #default="{ row }">{{ stepCount(row.steps) }}</template>
      </el-table-column>
      <el-table-column label="版本" width="80">
        <template #default="{ row }">v{{ row.version }}</template>
      </el-table-column>
      <el-table-column prop="updatedAt" label="更新时间" width="180" />
      <el-table-column label="操作" width="280" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" size="small" @click="openEdit(row)">编辑</el-button>
          <el-button link size="small" @click="openVersions(row)">版本</el-button>
          <el-button link size="small" @click="openImpact(row)">影响面</el-button>
          <el-button link size="small" @click="openFork(row)">Fork</el-button>
          <el-button link type="danger" size="small" @click="remove(row)">删除</el-button>
        </template>
      </el-table-column>
    </el-table>

    <!-- 编辑抽屉 -->
    <el-drawer v-model="editVisible" :title="editId ? '编辑步骤组' : '新建步骤组'" size="60%" destroy-on-close>
      <div class="sg-edit">
        <div class="sg-field"><label>名称<span class="req">*</span></label><el-input v-model="form.name" placeholder="步骤组名称" /></div>
        <div class="sg-field"><label>描述</label><el-input v-model="form.description" placeholder="用途说明" /></div>
        <div class="sg-field"><label>步骤编排</label><StepsEditor v-model="editSteps" :project-id="projectId" /></div>
        <div class="sg-field">
          <label>入参声明（JSON 数组 [{name,type,def,required}]）</label>
          <el-input v-model="form.params" type="textarea" :rows="3" placeholder='[{"name":"payee","type":"string","required":true,"def":""}]' />
        </div>
        <div class="sg-field">
          <label>出参映射（JSON 数组 [{name,from}]）</label>
          <el-input v-model="form.outputs" type="textarea" :rows="2" placeholder='[{"name":"txnId","from":"runtime.txnId"}]' />
        </div>
        <div class="sg-edit-foot">
          <el-button @click="editVisible = false">取消</el-button>
          <el-button type="primary" :loading="saving" @click="save">保存（自动生成版本快照）</el-button>
        </div>
      </div>
    </el-drawer>

    <!-- 版本快照 -->
    <el-dialog v-model="versionsVisible" title="版本快照" width="640px">
      <el-table :data="versions" max-height="400">
        <el-table-column label="版本" width="80"><template #default="{ row }">v{{ row.version }}</template></el-table-column>
        <el-table-column prop="name" label="名称" min-width="160" />
        <el-table-column prop="createdAt" label="时间" width="180" />
        <el-table-column label="操作" width="100">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="rollback(row)">回滚到此</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-dialog>

    <!-- 影响面 -->
    <el-dialog v-model="impactVisible" title="引用影响面" width="560px">
      <el-table :data="impact" max-height="400" empty-text="暂无用例引用该资产">
        <el-table-column prop="caseName" label="用例名称" min-width="240" />
        <el-table-column prop="caseId" label="用例ID" width="200" />
      </el-table>
    </el-dialog>

    <!-- Fork -->
    <el-dialog v-model="forkVisible" title="Fork 到其他项目" width="480px">
      <el-select v-model="forkTarget" placeholder="选择目标项目" class="sg-fork-select">
        <el-option v-for="p in projectStore.projects" :key="p.id" :label="p.name" :value="p.id" />
      </el-select>
      <template #footer>
        <el-button @click="forkVisible = false">取消</el-button>
        <el-button type="primary" :disabled="!forkTarget" @click="doFork">Fork（纯拷贝）</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { ref, reactive, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useProjectStore } from '@/stores'
import StepsEditor from '@/components/steps/StepsEditor.vue'
import { parseSteps, serializeSteps, type StepItem } from '@/utils/steps'
import {
  getStepGroups, createStepGroup, updateStepGroup, deleteStepGroup,
  getStepGroupVersions, rollbackStepGroup, getStepGroupImpact, forkStepGroup,
  type StepGroup, type StepGroupVersion, type StepGroupImpact,
} from '@/api/step-groups'

const projectStore = useProjectStore()
const projectId = ref('')
const groups = ref<StepGroup[]>([])
const loading = ref(false)

const editVisible = ref(false)
const editId = ref('')
const editSteps = ref<StepItem[]>([])
const saving = ref(false)
const form = reactive({ name: '', description: '', params: '[]', outputs: '[]' })

const versionsVisible = ref(false)
const versions = ref<StepGroupVersion[]>([])
const impactVisible = ref(false)
const impact = ref<StepGroupImpact[]>([])
const forkVisible = ref(false)
const forkTarget = ref('')
const forkSource = ref('')

const stepCount = (steps?: string) => parseSteps(steps).length

async function load() {
  if (!projectId.value) { groups.value = []; return }
  loading.value = true
  try { groups.value = (await getStepGroups(projectId.value)) as unknown as StepGroup[] }
  catch { groups.value = [] }
  finally { loading.value = false }
}

function openCreate() {
  editId.value = ''
  editSteps.value = []
  form.name = ''; form.description = ''; form.params = '[]'; form.outputs = '[]'
  editVisible.value = true
}
function openEdit(row: StepGroup) {
  editId.value = row.id || ''
  editSteps.value = parseSteps(row.steps)
  form.name = row.name || ''; form.description = row.description || ''
  form.params = row.params || '[]'; form.outputs = row.outputs || '[]'
  editVisible.value = true
}
async function save() {
  if (!form.name.trim()) { ElMessage.warning('请输入名称'); return }
  saving.value = true
  const payload = {
    projectId: projectId.value, name: form.name.trim(), description: form.description.trim(),
    steps: serializeSteps(editSteps.value), params: form.params || '[]', outputs: form.outputs || '[]',
  }
  try {
    if (editId.value) await updateStepGroup(editId.value, payload)
    else await createStepGroup(payload)
    ElMessage.success('已保存')
    editVisible.value = false
    await load()
  } catch (e: any) {
    ElMessage.error(e?.response?.data?.error || '保存失败')
  } finally { saving.value = false }
}
async function openVersions(row: StepGroup) {
  versions.value = (await getStepGroupVersions(row.id!)) as unknown as StepGroupVersion[]
  versionsVisible.value = true
}
async function rollback(row: StepGroupVersion) {
  try {
    await ElMessageBox.confirm(`回滚到 v${row.version}？将以该快照内容生成新版本。`, '回滚确认')
    await rollbackStepGroup(row.groupId, row.version)
    ElMessage.success('已回滚（生成新版本）')
    versionsVisible.value = false
    await load()
  } catch { /* 取消 */ }
}
async function openImpact(row: StepGroup) {
  impact.value = (await getStepGroupImpact(row.id!)) as unknown as StepGroupImpact[]
  impactVisible.value = true
}
function openFork(row: StepGroup) {
  forkSource.value = row.id || ''
  forkTarget.value = ''
  forkVisible.value = true
}
async function doFork() {
  try {
    await forkStepGroup(forkSource.value, forkTarget.value)
    ElMessage.success('已 Fork 到目标项目')
    forkVisible.value = false
  } catch (e: any) { ElMessage.error(e?.response?.data?.error || 'Fork 失败') }
}
async function remove(row: StepGroup) {
  try {
    await ElMessageBox.confirm(`删除步骤组「${row.name}」？被用例引用时将无法删除。`, '删除确认', { type: 'warning' })
    await deleteStepGroup(row.id!)
    ElMessage.success('已删除')
    await load()
  } catch (e: any) {
    if (e !== 'cancel') ElMessage.error(e?.response?.data?.error || '删除失败')
  }
}

onMounted(async () => {
  if (!projectStore.projects.length) await projectStore.fetchAllProjects()
  projectId.value = projectStore.currentProject?.id || projectStore.projects[0]?.id || ''
  await load()
})
</script>

<style scoped lang="scss">
.step-groups-view { padding: 16px; display: flex; flex-direction: column; gap: 12px; }
.sg-toolbar { display: flex; align-items: center; gap: 10px; }
.sg-project { width: 220px; }
.sg-spacer { flex: 1; }
.sg-hint { font-size: 12px; color: var(--el-text-color-secondary); }
.sg-edit { display: flex; flex-direction: column; gap: 14px; padding: 0 4px; }
.sg-field { display: flex; flex-direction: column; gap: 6px; }
.sg-field label { font-size: 13px; color: var(--el-text-color-secondary); }
.req { color: var(--el-color-danger); margin-left: 2px; }
.sg-edit-foot { display: flex; justify-content: flex-end; gap: 10px; padding-top: 8px; }
.sg-fork-select { width: 100%; }
</style>