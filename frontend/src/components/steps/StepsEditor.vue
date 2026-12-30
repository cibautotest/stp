<template>
  <div class="steps-editor" :class="{ nested: depth > 0 }">
    <div class="se-toolbar">
      <el-popover placement="bottom-start" :width="320" trigger="click" popper-class="se-add-popper">
        <template #reference>
          <el-button type="primary" plain size="small" :disabled="!editable"><span class="se-ico">＋</span>添加步骤</el-button>
        </template>
        <div class="se-add-menu">
          <div v-for="g in STEP_GROUPS" :key="g.id" class="se-add-group">
            <div class="se-add-group-head" @click="toggleGroup(g.id)">
              <span>{{ g.label }}</span>
              <span class="se-add-count">{{ typesOfGroup(g.id).length }}</span>
              <span class="se-add-arrow">{{ openGroup === g.id ? '▾' : '▸' }}</span>
            </div>
            <div v-if="openGroup === g.id" class="se-add-types">
              <div v-for="t in typesOfGroup(g.id)" :key="t.key" class="se-add-type" @click="addStep(t.key)">
                <span class="se-badge" :style="badgeStyle(t.key)">{{ t.def.label }}</span>
                <span>{{ t.def.cn }}</span>
              </div>
            </div>
          </div>
        </div>
      </el-popover>
      <el-button plain size="small" :disabled="!steps.length" :title="allExpanded ? '收起全部步骤' : '展开全部步骤'" @click="toggleExpandAll">
        {{ allExpanded ? '全部收起' : '全部展开' }}
      </el-button>
      <el-button v-if="depth === 0" plain size="small" :disabled="!steps.length" @click="preview = !preview">{{ preview ? '退出预览' : '执行预览' }}</el-button>
      <el-button v-if="depth === 0 && editable && projectId" plain size="small" :disabled="!steps.length" @click="saveAsGroup">存为步骤组</el-button>
      <div class="se-spacer"></div>
      <el-input v-if="depth === 0" v-model="searchQ" class="se-search" size="small" placeholder="搜索步骤…" clearable :prefix-icon="Search" />
      <span class="se-hint">{{ steps.length }} 步</span>
    </div>

    <!-- 内联执行预览：步骤行 ↔ 派生 NLP 逐行对齐（白底黑字） -->
    <div v-if="preview && depth === 0" class="se-preview">
      <div class="se-pv-head"><span>步骤（已收起）</span><span>派生 NLP · 执行所见</span></div>
      <div v-for="(s, i) in steps" :key="s.id" class="se-pv-row">
        <div class="se-pv-step">
          <span class="se-idx">{{ i + 1 }}</span>
          <span class="se-badge" :style="badgeStyle(s.type)">{{ typeDef(s.type).label }}</span>
          <span class="se-pv-name">{{ s.name || descOf(s) }}</span>
        </div>
        <div class="se-pv-nlp">{{ descOf(s) }}</div>
      </div>
      <div v-if="!steps.length" class="se-empty">还没有步骤</div>
      <div v-if="runtimeOutputs.length" class="se-runtime">
        <div class="se-runtime-head">运行时变量（提取步产出 · 执行期写入 <code>${runtime.*}</code>）</div>
        <div v-for="r in runtimeOutputs" :key="r.id" class="se-runtime-row">
          <span class="se-runtime-var">{{ r.output }}</span>
          <span class="se-runtime-from">← {{ r.name || descOf(r) }}</span>
        </div>
      </div>
    </div>

    <!-- 步骤卡片列表 -->
    <div v-else class="se-list">
      <div v-if="!steps.length" class="se-empty">还没有步骤 —— 点击「添加步骤」开始编排</div>
      <div
        v-for="s in filteredSteps" :key="s.id"
        class="se-step" :class="{ collapsed: !expanded.has(s.id), flash: flashId === s.id, group: s.type === 'group' }"
        :data-sid="s.id" draggable="true"
        @dragstart="onDragStart($event, s.id)" @dragover.prevent @drop="onDrop($event, s.id)"
      >
        <div class="se-head" @click="toggle(s.id)">
          <span class="se-grip" title="拖动调整步骤顺序"><el-icon><Rank /></el-icon></span>
          <span class="se-idx">{{ indexOf(s.id) + 1 }}</span>
          <el-icon class="se-chev" :class="{ 'is-open': expanded.has(s.id) }"><ArrowRight /></el-icon>
          <!-- 展开时类型徽章即类型选择器（合一），收缩时仅展示静态徽章 -->
          <el-select
            v-if="expanded.has(s.id)"
            v-model="s.type"
            size="small"
            class="se-type-select"
            :style="typeSelectStyle(s.type)"
            :fit-input-width="false"
            :disabled="!editable"
            title="切换操作类型"
            @change="onTypeChange(s)"
            @click.stop
          >
            <template #label>{{ typeDef(s.type).label }}</template>
            <el-option-group v-for="g in STEP_GROUPS" :key="g.id" :label="g.label">
              <el-option v-for="t in typesOfGroup(g.id)" :key="t.key" :label="`${t.def.label} · ${t.def.cn}`" :value="t.key" />
            </el-option-group>
          </el-select>
          <span v-else class="se-badge" :style="badgeStyle(s.type)">{{ typeDef(s.type).label }}</span>
          <el-input v-if="expanded.has(s.id)" v-model="s.name" size="small" class="se-name-input" placeholder="填写步骤名称" @click.stop />
          <span v-else class="se-sum-name" :class="{ unnamed: !s.name }">{{ s.name || descOf(s) || '（未命名步骤）' }}</span>
          <span v-if="s.type === 'group'" class="se-group-count">{{ (s.steps || []).length }} 步</span>
          <div class="se-spacer"></div>
          <!-- 仅突出「不缓存」这个异常态，默认缓存不占视觉 -->
          <el-tag
            v-if="s.cacheable === false && s.type !== 'group' && s.type !== 'ref'"
            size="small" type="warning" effect="plain" class="se-cache" :class="{ 'is-clickable': editable }"
            @click.stop="editable && toggleCache(s)"
          >
            不缓存
          </el-tag>
          <div v-if="editable" class="se-actions" @click.stop>
            <el-button
              v-if="s.type !== 'group' && s.type !== 'ref'"
              link size="small" class="se-act" :class="{ 'is-off': s.cacheable === false }"
              :title="s.cacheable === false ? '缓存已关闭，点击开启' : '缓存已开启，点击关闭'"
              @click="toggleCache(s)"
            >
              <el-icon><Refresh /></el-icon>
            </el-button>
            <el-button link size="small" class="se-act" title="上移" :disabled="indexOf(s.id) === 0" @click="move(s.id, -1)"><el-icon><ArrowUp /></el-icon></el-button>
            <el-button link size="small" class="se-act" title="下移" :disabled="indexOf(s.id) === steps.length - 1" @click="move(s.id, 1)"><el-icon><ArrowDown /></el-icon></el-button>
            <el-button link size="small" class="se-act" title="复制步骤" @click="dup(s.id)"><el-icon><CopyDocument /></el-icon></el-button>
            <el-button link size="small" class="se-act is-danger" title="删除步骤" @click="remove(s.id)"><el-icon><Delete /></el-icon></el-button>
          </div>
        </div>
        <div v-if="expanded.has(s.id)" class="se-body">
          <!-- group：递归嵌套子步骤 -->
          <template v-if="s.type === 'group'">
            <StepsEditor :model-value="s.steps || []" :editable="editable" :project-id="projectId" :depth="depth + 1" @update:model-value="(v) => updateGroupSteps(s, v)" />
          </template>
          <!-- ref：资产选择 + 实参绑定 -->
          <template v-else-if="s.type === 'ref'">
            <div class="se-field wide">
              <label>引用步骤组资产</label>
              <el-select v-model="s.params.assetId" size="small" filterable placeholder="选择项目内步骤组资产" @change="onRefAssetChange(s)">
                <el-option v-for="a in assets" :key="a.id" :label="`${a.name}（v${a.version}）`" :value="a.id" />
              </el-select>
            </div>
            <div v-for="param in refAssetParams(s)" :key="param.name" class="se-field wide">
              <label>入参 {{ param.name }}<span v-if="param.required" class="se-req">*</span>（{{ param.type || 'string' }}）</label>
              <el-input v-model="s.params.bindings[param.name]" size="small" :placeholder="param.def ? `默认 ${param.def}` : '字面量或 ${case.*}/${env.*}'" />
            </div>
            <div v-if="!s.params.assetId" class="se-noform">请选择引用的步骤组资产</div>
          </template>
          <!-- 普通类型：按类型参数表单 -->
          <template v-else>
            <div v-for="f in typeDef(s.type).fields" :key="f.k" class="se-field" :class="{ wide: f.wide, narrow: f.narrow }">
              <label>{{ f.l }}</label>
              <el-select v-if="f.kind === 'select'" v-model="s.params[f.k]" size="small">
                <el-option v-for="o in f.opts" :key="o[0]" :label="o[1]" :value="o[0]" />
              </el-select>
              <el-input v-else-if="f.kind === 'textarea' || f.kind === 'code'" v-model="s.params[f.k]" type="textarea" :rows="f.kind === 'code' ? 3 : 2" :placeholder="f.ph" />
              <el-input v-else v-model="s.params[f.k]" size="small" :placeholder="f.ph" />
            </div>
            <div v-if="!typeDef(s.type).fields.length" class="se-noform">该类型无需参数</div>
          </template>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { ref, computed, watch, onMounted } from 'vue'
import { Search, Rank, ArrowRight, ArrowUp, ArrowDown, CopyDocument, Delete, Refresh } from '@element-plus/icons-vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  StepItem, STEP_GROUPS, STEP_TYPES, typeDef, descOf, newStep,
  defaultCacheable, stepId, serializeSteps, isExtractType,
} from '@/utils/steps'
import { getStepGroups, createStepGroup, type StepGroup } from '@/api/step-groups'

const props = withDefaults(defineProps<{
  modelValue: StepItem[]
  editable?: boolean
  projectId?: string
  depth?: number
}>(), { editable: true, projectId: '', depth: 0 })
const emit = defineEmits<{ (e: 'update:modelValue', v: StepItem[]): void }>()

const steps = computed(() => props.modelValue || [])
const expanded = ref<Set<string>>(new Set())
const openGroup = ref<string>('free')
const preview = ref(false)
const searchQ = ref('')
const flashId = ref('')
const assets = ref<StepGroup[]>([])
let dragId = ''

const COLOR: Record<string, string> = {
  primary: '#4d6bfe', info: '#3b82f6', cyan: '#0891b2', success: '#16a34a',
  warning: '#d97706', violet: '#7c3aed', orange: '#ea580c',
}
function badgeStyle(type: string) {
  const c = COLOR[typeDef(type).color] || COLOR.primary
  return { '--badge-c': c, '--badge-bg': `${c}1a`, '--badge-border': `${c}55` }
}
/** 类型选择器按短标签长度给出固定宽度（el-select 选中文本绝对定位，auto 宽度会塌陷成只有箭头） */
function typeSelectStyle(type: string) {
  const len = typeDef(type).label.length
  return { ...badgeStyle(type), width: `${Math.round(len * 6.8 + 30)}px` }
}
function typesOfGroup(gid: string) {
  return Object.entries(STEP_TYPES).filter(([, d]) => d.group === gid).map(([key, def]) => ({ key, def }))
}
function indexOf(id: string) { return steps.value.findIndex((s) => s.id === id) }

const filteredSteps = computed(() => {
  const q = searchQ.value.trim().toLowerCase()
  if (!q) return steps.value
  return steps.value.filter((s) => (s.name || '').toLowerCase().includes(q) || descOf(s).toLowerCase().includes(q)
    || JSON.stringify(s.params).toLowerCase().includes(q))
})

/** 预览运行时变量面板：提取步声明的 output（执行期由引擎写入 runtime 作用域） */
const runtimeOutputs = computed(() => steps.value.filter((s) => isExtractType(s.type) && s.output))

async function loadAssets() {
  if (!props.projectId) return
  try { assets.value = (await getStepGroups(props.projectId)) as unknown as StepGroup[] } catch { assets.value = [] }
}
onMounted(loadAssets)
watch(() => props.projectId, loadAssets)

function refAssetParams(s: StepItem): Array<{ name: string; type?: string; def?: string; required?: boolean }> {
  const asset = assets.value.find((a) => a.id === s.params.assetId)
  if (!asset?.params) return []
  try { return JSON.parse(asset.params) } catch { return [] }
}
function onRefAssetChange(s: StepItem) {
  const asset = assets.value.find((a) => a.id === s.params.assetId)
  s.params.assetName = asset?.name || ''
  if (!s.params.bindings) s.params.bindings = {}
  commit()
}

function commit() { emit('update:modelValue', [...steps.value]) }
function updateGroupSteps(s: StepItem, v: StepItem[]) { s.steps = v; commit() }
function toggleGroup(gid: string) { openGroup.value = openGroup.value === gid ? '' : gid }
function addStep(type: string) {
  const s = newStep(type)
  if (type === 'group') s.steps = []
  if (type === 'ref') s.params.bindings = {}
  steps.value.push(s)
  expanded.value.add(s.id)
  commit()
}
function toggle(id: string) {
  if (expanded.value.has(id)) expanded.value.delete(id)
  else expanded.value.add(id)
}
const allExpanded = computed(() => steps.value.length > 0 && steps.value.every((s) => expanded.value.has(s.id)))
function toggleExpandAll() {
  if (allExpanded.value) expanded.value.clear()
  else steps.value.forEach((s) => expanded.value.add(s.id))
}
function toggleCache(s: StepItem) { s.cacheable = s.cacheable === false; commit() }
function onTypeChange(s: StepItem) {
  const def = typeDef(s.type)
  const params: Record<string, any> = {}
  def.fields.forEach((f) => { params[f.k] = f.kind === 'select' ? (f.opts?.[0]?.[0] ?? '') : (s.params[f.k] ?? '') })
  s.params = params
  s.cacheable = defaultCacheable(s.type)
  if (s.type === 'group') s.steps = s.steps || []
  else delete s.steps
  if (s.type === 'ref') s.params.bindings = {}
  commit()
}
function move(id: string, dir: number) {
  const arr = steps.value
  const i = indexOf(id); const j = i + dir
  if (i < 0 || j < 0 || j >= arr.length) return
  ;[arr[i], arr[j]] = [arr[j], arr[i]]
  commit()
}
function dup(id: string) {
  const arr = steps.value
  const i = indexOf(id); if (i < 0) return
  const copy: StepItem = JSON.parse(JSON.stringify(arr[i]))
  reId(copy)
  arr.splice(i + 1, 0, copy)
  expanded.value.add(copy.id)
  commit()
}
function reId(s: StepItem) {
  s.id = stepId()
  ;(s.steps || []).forEach(reId)
}
function remove(id: string) {
  const arr = steps.value
  const i = indexOf(id); if (i >= 0) arr.splice(i, 1)
  expanded.value.delete(id)
  commit()
}
function onDragStart(e: DragEvent, id: string) { dragId = id; e.dataTransfer?.setData('text/plain', id) }
function onDrop(_e: DragEvent, targetId: string) {
  if (!dragId || dragId === targetId) return
  const arr = steps.value
  const from = indexOf(dragId); const to = indexOf(targetId)
  if (from < 0 || to < 0) return
  const [m] = arr.splice(from, 1); arr.splice(to, 0, m)
  dragId = ''
  commit()
}
async function saveAsGroup() {
  if (!props.projectId) { ElMessage.warning('缺少项目'); return }
  try {
    const { value: name } = await ElMessageBox.prompt('输入步骤组资产名称', '存为步骤组', {
      confirmButtonText: '保存', cancelButtonText: '取消', inputPattern: /\S+/, inputErrorMessage: '名称不能为空',
    })
    await createStepGroup({ projectId: props.projectId, name: name.trim(), steps: serializeSteps(steps.value), params: '[]', outputs: '[]' })
    ElMessage.success('已保存为步骤组资产')
    await loadAssets()
  } catch { /* 取消 */ }
}
watch(searchQ, (q) => {
  if (!q.trim()) return
  const hit = filteredSteps.value[0]
  if (hit) { expanded.value.add(hit.id); flashId.value = hit.id; setTimeout(() => { flashId.value = '' }, 1500) }
})
</script>

<style scoped lang="scss">
.steps-editor { display: flex; flex-direction: column; gap: 10px; }
.steps-editor.nested { padding: 8px; background: var(--el-fill-color-lighter); border-radius: 8px; }
.se-toolbar { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.se-spacer { flex: 1; }
.se-search { width: 180px; }
.se-hint { font-size: 12px; color: var(--el-text-color-secondary); font-variant-numeric: tabular-nums; }
.se-list { display: flex; flex-direction: column; gap: 8px; }
.se-empty { padding: 20px 0; text-align: center; color: var(--el-text-color-secondary); font-size: 13px; }
.se-step { border: 1px solid var(--el-border-color-light); border-radius: 8px; background: var(--el-bg-color); overflow: hidden; transition: border-color .15s; }
.se-step:hover { border-color: var(--el-border-color); }
.se-step.group { border-color: var(--el-color-primary-light-5); }
.se-step.flash { border-color: var(--el-color-primary); box-shadow: 0 0 0 3px rgba(77, 107, 254, .18); }
.se-head { display: flex; align-items: center; gap: 6px; min-height: 38px; padding: 6px 10px; cursor: pointer; }
.se-grip { display: inline-flex; flex: 0 0 auto; color: var(--el-text-color-placeholder); cursor: grab; }
.se-grip .el-icon { font-size: 14px; }
.se-grip:active { cursor: grabbing; }
.se-idx { min-width: 16px; flex: 0 0 auto; text-align: right; font-size: 12px; font-variant-numeric: tabular-nums; color: var(--el-text-color-secondary); }
.se-chev { flex: 0 0 auto; font-size: 12px; color: var(--el-text-color-placeholder); transition: transform .15s; }
.se-chev.is-open { transform: rotate(90deg); }
.se-badge { font-family: ui-monospace, SFMono-Regular, Consolas, monospace; font-size: 11px; font-weight: 600; padding: 1px 7px; border-radius: 6px; flex: 0 0 auto; color: var(--badge-c); background: var(--badge-bg); border: 1px solid var(--badge-border); }
/* 展开态：类型徽章与类型选择器合一，外观仍是徽章；el-select 选中文本为绝对定位，需显式给宽度才能显示 */
.se-type-select { flex: 0 0 auto; }
.se-type-select :deep(.el-select__wrapper) {
  min-height: 22px; height: 22px; padding: 0 4px 0 8px; gap: 2px;
  background: var(--badge-bg); box-shadow: 0 0 0 1px var(--badge-border) inset;
  border-radius: 6px; font-family: ui-monospace, SFMono-Regular, Consolas, monospace; font-size: 11px; font-weight: 600;
}
.se-type-select :deep(.el-select__wrapper:hover),
.se-type-select :deep(.el-select__wrapper.is-focused) { box-shadow: 0 0 0 1px var(--badge-c) inset; }
.se-type-select :deep(.el-select__selected-item),
.se-type-select :deep(.el-select__placeholder),
.se-type-select :deep(.el-select__caret) { color: var(--badge-c); font-family: inherit; font-size: 11px; font-weight: 600; }
.se-name-input { flex: 1; min-width: 100px; }
.se-sum-name { flex: 1; min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; font-size: 13px; font-weight: 500; }
.se-sum-name.unnamed { color: var(--el-text-color-placeholder); font-weight: 400; }
.se-group-count { flex: 0 0 auto; font-size: 11px; color: var(--el-color-primary); background: var(--el-color-primary-light-9); padding: 1px 7px; border-radius: 6px; }
.se-cache { flex: 0 0 auto; }
.se-cache.is-clickable { cursor: pointer; }
.se-actions { display: inline-flex; align-items: center; flex: 0 0 auto; opacity: 0; pointer-events: none; transition: opacity .15s; }
.se-head:hover .se-actions, .se-head:focus-within .se-actions { opacity: 1; pointer-events: auto; }
@media (hover: none) { .se-actions { opacity: 1; pointer-events: auto; } }
.se-actions .se-act { margin: 0; padding: 0 3px; height: 20px; color: var(--el-text-color-secondary); }
.se-actions .se-act:hover { color: var(--el-color-primary); }
.se-actions .se-act.is-off { color: var(--el-color-warning); }
.se-actions .se-act.is-danger:hover { color: var(--el-color-danger); }
.se-body { display: flex; flex-wrap: wrap; gap: 10px; padding: 12px 14px 12px 43px; border-top: 1px solid var(--el-border-color-lighter); }
.se-field { display: flex; flex-direction: column; gap: 4px; flex: 1; min-width: 160px; }
.se-field.wide { flex-basis: 100%; }
.se-field.narrow { flex: 0 0 140px; min-width: 120px; }
.se-field label { font-size: 12px; color: var(--el-text-color-secondary); }
.se-req { color: var(--el-color-danger); margin-left: 2px; }
.se-noform { font-size: 12px; color: var(--el-text-color-placeholder); }
.se-preview { border: 1px solid var(--el-border-color-light); border-radius: 8px; overflow: hidden; }
.se-pv-head { display: flex; gap: 14px; padding: 8px 14px; background: var(--el-fill-color-light); font-size: 11px; font-weight: 600; color: var(--el-text-color-secondary); }
.se-pv-head span:first-child { flex: 1; }
.se-pv-head span:last-child { flex: 0 0 420px; }
.se-pv-row { display: flex; gap: 14px; align-items: center; padding: 8px 14px; border-top: 1px solid var(--el-border-color-lighter); }
.se-pv-step { flex: 1; min-width: 0; display: flex; align-items: center; gap: 8px; }
.se-pv-name { flex: 1; min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; font-size: 13px; font-weight: 500; }
.se-pv-nlp { flex: 0 0 420px; background: #fff; color: #111; border: 1px solid var(--el-border-color-light); border-radius: 6px; padding: 6px 10px; font-family: monospace; font-size: 12px; white-space: pre-wrap; word-break: break-all; }
.se-runtime { border-top: 1px solid var(--el-border-color-lighter); padding: 8px 14px; background: var(--el-fill-color-lighter); }
.se-runtime-head { font-size: 11px; font-weight: 600; color: var(--el-text-color-secondary); margin-bottom: 6px; }
.se-runtime-head code { font-family: monospace; color: var(--el-color-primary); }
.se-runtime-row { display: flex; gap: 10px; align-items: center; font-size: 12px; padding: 2px 0; }
.se-runtime-var { font-family: monospace; color: var(--el-color-primary); background: var(--el-color-primary-light-9); padding: 1px 7px; border-radius: 5px; }
.se-runtime-from { color: var(--el-text-color-secondary); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.se-add-menu { max-height: 360px; overflow-y: auto; }
.se-add-group-head { display: flex; align-items: center; gap: 8px; padding: 7px 8px; cursor: pointer; border-radius: 6px; font-size: 13px; }
.se-add-group-head:hover { background: var(--el-fill-color-light); }
.se-add-count { margin-left: auto; font-size: 11px; color: var(--el-text-color-secondary); }
.se-add-arrow { font-size: 10px; color: var(--el-text-color-placeholder); }
.se-add-types { padding: 2px 0 6px 8px; }
.se-add-type { display: flex; align-items: center; gap: 8px; padding: 5px 8px; cursor: pointer; border-radius: 6px; font-size: 12px; }
.se-add-type:hover { background: var(--el-color-primary-light-9); }
</style>