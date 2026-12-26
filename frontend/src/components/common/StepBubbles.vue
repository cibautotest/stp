<template>
  <div class="step-bubbles">
    <transition name="fade">
      <div v-if="!modelValue.length" class="bubbles-empty">{{ emptyText }}</div>
    </transition>
    <!-- 列表过渡：新增 / 删除 / 上下移动时其余气泡平滑补位 -->
    <transition-group name="list">
    <div
      v-for="(step, index) in modelValue"
      :key="step.id"
      class="bubble"
      :class="[
        'is-' + step.status,
        {
          'is-dragging': dragIndex === index,
          'is-drop-before': showDrop(index, 'before'),
          'is-drop-after': showDrop(index, 'after'),
        },
      ]"
      :draggable="editable && dragReadyId === step.id"
      :data-editing="editingId === step.id ? 'true' : undefined"
      @dragstart="onDragStart($event, index)"
      @dragend="onDragEnd"
      @dragover="onDragOver($event, index)"
      @drop="onDrop($event, index)"
    >
      <span
        v-if="editable"
        class="bubble-drag"
        title="拖动调整步骤顺序"
        @mousedown="startDragReady(step.id)"
      >
        <el-icon><Rank /></el-icon>
      </span>
      <span class="bubble-index">{{ index + 1 }}</span>
      <div class="bubble-body">
        <div v-if="hasStepMeta(step)" class="bubble-head">
          <!-- 操作类型未知（method 为空，如已落库的用例描述）时不显示类型标签 -->
          <span v-if="step.method" class="bubble-method" :title="METHOD_LABELS[step.method] || ''">{{ step.method }}</span>
          <span v-if="step.method === FORM_FILL_METHOD" class="bubble-method-label">{{ METHOD_LABELS[FORM_FILL_METHOD] }}</span>
          <span v-if="isDynamic(step.instruction)" class="bubble-flag is-dynamic">动态</span>
          <span v-if="step.status === 'needs_confirmation'" class="bubble-flag is-confirm">待确认</span>
          <span v-else-if="step.status === 'manual_review'" class="bubble-flag is-review">需人工检查</span>
          <span v-if="!canEditContext && hasContext(step)" class="bubble-flag is-context">上下文</span>
        </div>

        <!-- 步骤操作与上下文入口：悬浮在气泡右上角，不参与文档流，不额外占用高度 -->
        <span class="bubble-tools" :class="{ 'is-visible': editingId === step.id || contextEditingId === step.id }">
          <el-button
            v-if="canEditContext"
            link
            size="small"
            class="bubble-ctx-btn"
            :class="{ 'has-context': hasContext(step) }"
            :title="hasContext(step) ? '编辑此步骤的补充上下文' : '为此步骤添加补充上下文（不作为业务步骤描述）'"
            :aria-label="hasContext(step) ? '编辑此步骤的补充上下文' : '为此步骤添加补充上下文'"
            @click.stop="toggleContextEditor(step.id)"
          >
            <el-icon><Document /></el-icon>
          </el-button>
          <span v-if="editable" class="bubble-actions">
            <el-button link size="small" type="primary" class="bubble-insert-btn" title="在此步骤上方插入步骤" @click.stop="insertAt(index)">
              <el-icon><Plus /></el-icon>上方
            </el-button>
            <el-button link size="small" type="primary" class="bubble-insert-btn" title="在此步骤下方插入步骤" @click.stop="insertAt(index + 1)">
              <el-icon><Plus /></el-icon>下方
            </el-button>
            <el-button link size="small" :disabled="index === 0" title="上移" @click.stop="move(index, -1)">
              <el-icon><ArrowUp /></el-icon>
            </el-button>
            <el-button link size="small" :disabled="index === modelValue.length - 1" title="下移" @click.stop="move(index, 1)">
              <el-icon><ArrowDown /></el-icon>
            </el-button>
            <el-button link size="small" type="danger" title="删除此步骤" @click.stop="remove(index)">
              <el-icon><Delete /></el-icon>
            </el-button>
          </span>
        </span>

        <!-- 传入变量树时用占位符编辑器：与文本编辑一致，输入 ${ 可联想环境变量 / 用例变量 -->
        <PlaceholderEditor
          v-if="editingId === step.id && variables !== undefined"
          :value="step.instruction"
          :ref="(el) => setEditorRef(step.id, el)"
          class="bubble-input"
          :min-rows="1"
          :variables="variables"
          :resolution="resolution"
          :environment-name="environmentName"
          @update:value="(v: string) => applyEdit(step.id, v)"
        />
        <el-input
          v-else-if="editingId === step.id"
          :model-value="step.instruction"
          type="textarea"
          :autosize="{ minRows: 1, maxRows: 6 }"
          class="bubble-input"
          @update:model-value="(v: string) => applyEdit(step.id, v)"
          @blur="editingId = null"
        />
        <div
          v-else
          class="bubble-text"
          :class="{ 'is-editable': editable }"
          :title="editable ? '点击编辑此步骤' : ''"
          @click="editable && startEdit(step.id)"
        >
          <template v-if="step.instruction">
            <template v-for="(seg, si) in tokenize(step.instruction)" :key="si">
              <template v-if="seg.type === 'parameter' && seg.name">
                <!-- 推测出来的参数：点击弹出按可能性排序的候选，最后一项是自定义 -->
                <el-popover
                  v-if="picker && picker.optionsFor(seg.name)"
                  :visible="pickName === seg.name"
                  trigger="click"
                  placement="bottom-start"
                  :width="320"
                  @update:visible="(v: boolean) => onPickToggle(seg.name, v)"
                >
                  <template #reference>
                    <mark
                      class="bubble-param"
                      :class="{ 'is-pickable': true, 'is-guessed': picker.isGuessed(seg.name) }"
                      :title="picker.isGuessed(seg.name) ? '推测结果，点击换成其它候选或自定义变量' : '点击更换变量'"
                      @click.stop
                    >{{ seg.text }}<el-icon class="param-caret"><ArrowDown /></el-icon></mark>
                  </template>
                  <div v-if="pickName === seg.name" class="param-pick" @click.stop>
                    <div class="pick-title">
                      把 <code>{{ seg.text }}</code> 换成
                      <span class="pick-hint">（按可能性从高到低）</span>
                    </div>
                    <div class="pick-list">
                      <button
                        v-for="opt in picker.optionsFor(seg.name)"
                        :key="opt.variable"
                        type="button"
                        class="pick-option"
                        :class="{ 'is-current': opt.variable === seg.name }"
                        @click="choose(seg.name, opt.variable)"
                      >
                        <span class="pick-var">{{ opt.variable }}</span>
                        <span v-if="opt.value" class="pick-value" :title="opt.value">{{ opt.value }}</span>
                        <span class="pick-source">{{ sourceLabel(opt.source, opt.variable === seg.name) }}</span>
                      </button>
                    </div>
                    <div class="pick-custom">
                      <el-input
                        v-model="customInput"
                        size="small"
                        placeholder="其它变量：输入变量名，如 customer.name"
                        @keyup.enter="chooseCustom(seg.name)"
                      />
                      <el-button size="small" type="primary" plain @click="chooseCustom(seg.name)">确定</el-button>
                    </div>
                    <div v-if="pickError" class="pick-error">{{ pickError }}</div>
                  </div>
                </el-popover>
                <mark v-else class="bubble-param">{{ seg.text }}</mark>
              </template>
              <template v-else>{{ seg.text }}</template>
            </template>
          </template>
          <span v-else class="bubble-blank">（空步骤，保存时会被忽略）</span>
        </div>

        <!-- 步骤级补充上下文：独立于业务步骤描述，仅作为该步 Midscene 提示 -->
        <div
          v-if="hasContext(step) && contextEditingId !== step.id"
          class="bubble-context-preview"
          :title="step.context"
          :class="{ 'is-editable': canEditContext }"
          @click.stop="canEditContext && toggleContextEditor(step.id)"
        >
          <span class="ctx-label">上下文</span>
          <span class="ctx-text">{{ contextExcerpt(step.context) }}</span>
        </div>
        <div
          v-if="canEditContext && contextEditingId === step.id"
          class="bubble-context-box"
          data-ctx-editing="true"
          @click.stop
        >
          <div class="ctx-head">
            <span class="ctx-title">步骤上下文（仅作为该步 AI 提示，不进入步骤描述）</span>
            <span class="ctx-count" :class="{ 'is-over': contextLength(step) > MAX_STEP_CONTEXT_LENGTH }">
              {{ contextLength(step) }}/{{ MAX_STEP_CONTEXT_LENGTH }}
            </span>
          </div>
          <PlaceholderEditor
            v-if="variables !== undefined"
            :value="step.context ?? ''"
            class="ctx-input"
            :min-rows="2"
            :variables="variables"
            :resolution="resolution"
            :environment-name="environmentName"
            @update:value="(v: string) => applyContextEdit(step.id, v)"
          />
          <el-input
            v-else
            :model-value="step.context ?? ''"
            type="textarea"
            :autosize="{ minRows: 2, maxRows: 6 }"
            class="ctx-input"
            placeholder="补充这一步的执行上下文，例如：这是一个很长的下拉选项框，看不到目标选项时先向下滚动再匹配"
            @update:model-value="(v: string) => applyContextEdit(step.id, v)"
          />
        </div>

        <!-- 表单批量填写：把「输入[字段]=值」拆成一行一个字段，一眼看清要填哪些控件 -->
        <div v-if="step.method === FORM_FILL_METHOD" class="bubble-form">
          <span v-for="(row, ri) in formFillRows(step)" :key="ri" class="form-row">
            <span class="form-type">{{ FORM_FILL_TYPE_LABELS[row.type] }}</span>{{ row.field }}
          </span>
          <span v-if="!formFillRows(step).length" class="form-invalid">格式应为：批量填写：输入[字段]=值；选择[字段]=选项；勾选[字段]</span>
        </div>

        <div v-if="step.issues.length" class="bubble-issues">
          <span v-for="(issue, ii) in step.issues" :key="ii">{{ issue }}</span>
        </div>
      </div>
    </div>
    </transition-group>
    <el-button v-if="editable" link type="primary" class="bubble-add" @click="add">+ 添加步骤</el-button>
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { ArrowUp, ArrowDown, Delete, Rank, Document, Plus } from '@element-plus/icons-vue'
import { PlaceholderEditor } from '@/components/code'
import {
  tokenizeInstruction, normalizeInstruction, moveStep, dropStep, insertStep, isDynamicInstruction,
  formFillRows, METHOD_LABELS, FORM_FILL_METHOD, FORM_FILL_TYPE_LABELS, isFormFillInstruction,
  type BubbleStep, type DropPosition,
} from '@/utils/stepBubbles'
import { MAX_STEP_CONTEXT_LENGTH } from '@/utils/stepContexts'
import type { ParameterPicker } from '@/composables/useParameterCandidates'
import type { JsonValue } from '@/utils/variableTree'
import type { PlaceholderResolution } from '@/types'

/**
 * 结构化步骤的气泡列表：每个气泡一个逻辑操作，展示 Midscene 操作类型，参数变量高亮。
 * 可编辑（改指令 / 上下移 / 删除 / 新增），编辑结果通过 v-model 回传；
 * 气泡里的指令就是 NLP 文本里的一行，调用方用 stepsToNlp 合成文本。
 * 传入 picker 后，推测出来的参数可以点击换成其它候选或自定义变量。
 * 传入 variables（带来源的变量树）时，气泡编辑使用占位符编辑器：
 * 输入 `${` 联想环境变量 / 用例变量、路径高亮与解析链卡片与文本编辑保持一致。
 */
const props = withDefaults(defineProps<{
  modelValue: BubbleStep[]
  editable?: boolean
  emptyText?: string
  /** 推测参数的候选（不传则参数只高亮、不可切换） */
  picker?: ParameterPicker
  /** 当前环境的嵌套变量树（带 case / env 来源）；不传（undefined）时退回普通文本编辑，不启用联想 */
  variables?: JsonValue | null
  resolution?: PlaceholderResolution | null
  environmentName?: string | null
  /** 是否允许在气泡上编辑步骤上下文（工作台里只读展示、不编辑） */
  contextEditable?: boolean
}>(), {
  editable: true,
  emptyText: '暂无步骤',
  resolution: null,
  environmentName: null,
  contextEditable: true,
})

const emit = defineEmits<{ (e: 'update:modelValue', v: BubbleStep[]): void }>()

const editingId = ref<string | null>(null)
/** 正在编辑步骤上下文的步骤 id */
const contextEditingId = ref<string | null>(null)
let addSeq = 0
const canEditContext = computed(() => props.editable && props.contextEditable)
const hasContext = (step: BubbleStep) => !!(step.context ?? '').trim()
/** 顶部标签行是否有内容（无标签时不渲染，让序号与步骤描述首行对齐、不占高度） */
const hasStepMeta = (step: BubbleStep) =>
  !!step.method
  || isDynamicInstruction(step.instruction)
  || step.status === 'needs_confirmation'
  || step.status === 'manual_review'
  || (!canEditContext.value && hasContext(step))
const contextLength = (step: BubbleStep) => (step.context ?? '').trim().length
const contextExcerpt = (text?: string) => {
  const single = (text ?? '').trim().replace(/\s+/g, ' ')
  return single.length > 60 ? `${single.slice(0, 60)}…` : single
}

/** 关闭上下文编辑并把值规整（trim、空值移除字段） */
const closeContextEditor = () => {
  const id = contextEditingId.value
  contextEditingId.value = null
  if (!id) return
  const target = props.modelValue.find(s => s.id === id)
  if (!target) return
  const raw = target.context ?? ''
  const trimmed = raw.trim()
  if (trimmed === raw) return
  emit('update:modelValue', props.modelValue.map((s) => {
    if (s.id !== id) return s
    const { context: _drop, ...rest } = s
    return trimmed ? { ...rest, context: trimmed } : rest
  }))
}

const toggleContextEditor = (id: string) => {
  if (contextEditingId.value === id) {
    closeContextEditor()
    return
  }
  closeContextEditor()
  editingId.value = null
  contextEditingId.value = id
}

const applyContextEdit = (id: string, text: string) => {
  let value = text ?? ''
  if (value.trim().length > MAX_STEP_CONTEXT_LENGTH) {
    ElMessage.warning(`单个步骤上下文不能超过 ${MAX_STEP_CONTEXT_LENGTH} 字符，已截断`)
    // 按 trim 后长度截断，尽量保留原文空白结构
    let count = 0
    let end = 0
    for (; end < value.length; end++) {
      if (!/\s/.test(value[end])) count++
      if (count > MAX_STEP_CONTEXT_LENGTH) break
    }
    value = value.slice(0, end).trimEnd()
  }
  emit('update:modelValue', props.modelValue.map(s => (s.id === id ? { ...s, context: value } : s)))
}

// ── 气泡编辑 ──
interface FocusableEditor { focus?: () => void }
const editorRefs = new Map<string, FocusableEditor>()
const setEditorRef = (id: string, el: unknown) => {
  if (el && typeof (el as FocusableEditor).focus === 'function') editorRefs.set(id, el as FocusableEditor)
  else editorRefs.delete(id)
}

/** 进入编辑并聚焦编辑器（占位符编辑器挂载后下一帧才可聚焦） */
const startEdit = (id: string) => {
  closeContextEditor()
  editingId.value = id
  nextTick(() => editorRefs.get(id)?.focus?.())
}

/** 占位符编辑器不随失焦关闭（联想列表 / 解析链卡片 / 变量选择弹窗点击都会失焦）：改为点击气泡外任意位置退出 */
const KEEP_EDITING_SELECTOR = '[data-editing="true"], [data-ctx-editing="true"], .bubble-ctx-btn, .cm-tooltip, .pe-popover, .el-overlay, .vp-dialog'
const onDocMouseDown = (event: MouseEvent) => {
  if (!editingId.value && !contextEditingId.value) return
  const target = event.target as HTMLElement | null
  if (!target || target.closest(KEEP_EDITING_SELECTOR)) return
  closeContextEditor()
  editingId.value = null
}
onMounted(() => document.addEventListener('mousedown', onDocMouseDown, true))

const tokenize = tokenizeInstruction
const isDynamic = isDynamicInstruction

// ── 推测参数的候选下拉 ──
const pickName = ref<string | null>(null)
const customInput = ref('')
const pickError = ref('')

const onPickToggle = (name: string | undefined, open: boolean) => {
  pickName.value = open && name ? name : null
  if (open) {
    customInput.value = ''
    pickError.value = ''
  }
}

const sourceLabel = (source: string | undefined, current: boolean) => {
  if (current) return '当前'
  if (source === 'ai') return '模型判断'
  if (source === 'rule') return '规则推荐'
  if (source === 'custom') return '自定义'
  return ''
}

const applyPick = (from: string | undefined, to: string) => {
  if (!props.picker || !from) return
  const error = props.picker.rebind(from, to)
  if (error) {
    pickError.value = error
    return
  }
  pickName.value = null
  ElMessage.success(to === from ? `已确认使用 \${${from}}` : `已把 \${${from}} 换成 \${${to}}（所有步骤同步更新）`)
}

const choose = (from: string | undefined, to: string) => applyPick(from, to)

const chooseCustom = (from: string | undefined) => {
  const to = customInput.value.trim()
  if (!to) { pickError.value = '请输入变量名'; return }
  applyPick(from, to)
}

const applyEdit = (id: string, text: string) => {
  emit('update:modelValue', props.modelValue.map((s) => {
    const instruction = normalizeInstruction(text)
    // 改完后是不是「批量填写：」格式决定气泡类型，字段行跟着指令走
    const method = isFormFillInstruction(instruction) ? FORM_FILL_METHOD : s.method === FORM_FILL_METHOD ? 'aiAct' : s.method
    return s.id === id ? { ...s, instruction, method } : s
  }))
}

const move = (index: number, offset: number) => {
  emit('update:modelValue', moveStep(props.modelValue, index, index + offset))
}

// ── 拖拽调整步骤顺序：按住左侧拖动手柄拖动气泡，放到目标气泡的上/下半区 ──
const dragReadyId = ref<string | null>(null)
const dragIndex = ref<number | null>(null)
const overIndex = ref<number | null>(null)
const dropPosition = ref<DropPosition>('before')

const onReadyMouseUp = () => {
  if (dragIndex.value === null) dragReadyId.value = null
}

const startDragReady = (id: string) => {
  dragReadyId.value = id
  window.addEventListener('mouseup', onReadyMouseUp, { once: true })
}

const showDrop = (index: number, position: DropPosition) =>
  dragIndex.value !== null && dragIndex.value !== index
  && overIndex.value === index && dropPosition.value === position

const resetDrag = () => {
  dragReadyId.value = null
  dragIndex.value = null
  overIndex.value = null
  dropPosition.value = 'before'
}

const onDragStart = (event: DragEvent, index: number) => {
  if (!props.editable || dragReadyId.value !== props.modelValue[index]?.id) {
    event.preventDefault()
    return
  }
  dragIndex.value = index
  editingId.value = null
  pickName.value = null
  if (event.dataTransfer) {
    event.dataTransfer.effectAllowed = 'move'
    event.dataTransfer.setData('text/plain', props.modelValue[index]?.id ?? String(index))
  }
}

const onDragOver = (event: DragEvent, index: number) => {
  if (!props.editable || dragIndex.value === null) return
  event.preventDefault()
  if (event.dataTransfer) event.dataTransfer.dropEffect = 'move'
  const el = event.currentTarget as HTMLElement | null
  if (!el) return
  const rect = el.getBoundingClientRect()
  dropPosition.value = event.clientY < rect.top + rect.height / 2 ? 'before' : 'after'
  overIndex.value = index
}

const onDrop = (event: DragEvent, index: number) => {
  event.preventDefault()
  if (!props.editable || dragIndex.value === null) {
    resetDrag()
    return
  }
  const next = dropStep(props.modelValue, dragIndex.value, index, dropPosition.value)
  resetDrag()
  if (next.some((step, i) => step !== props.modelValue[i])) {
    emit('update:modelValue', next)
  }
}

const onDragEnd = () => resetDrag()

onBeforeUnmount(() => {
  window.removeEventListener('mouseup', onReadyMouseUp)
  document.removeEventListener('mousedown', onDocMouseDown, true)
})

const remove = (index: number) => {
  emit('update:modelValue', props.modelValue.filter((_, i) => i !== index))
}

const createStep = (): BubbleStep => ({
  id: `manual-${Date.now().toString(36)}-${addSeq++}`,
  // 现有气泡都不知道操作类型时（已落库的用例描述），新增的步骤同样不标
  method: props.modelValue.some(s => s.method) ? 'aiAct' : '',
  instruction: '',
  status: 'optimized',
  issues: [],
  source: 'manual',
})

/** 在 at 位置插入空白步骤并进入编辑；at 为原步骤 index 表示上方插入，index + 1 表示下方插入 */
const insertAt = (at: number) => {
  const step = createStep()
  emit('update:modelValue', insertStep(props.modelValue, at, step))
  startEdit(step.id)
}

const add = () => insertAt(props.modelValue.length)
</script>

<style lang="scss" scoped>
.step-bubbles {
  // 列表过渡删除时脱离文档流，容器需要定位基准
  position: relative;
  display: flex;
  flex-direction: column;
  gap: 8px;

  .bubbles-empty {
    font-size: 13px;
    color: var(--color-text-secondary);
    padding: 8px 0;
  }

  .bubble {
    position: relative;
    display: flex;
    gap: 10px;
    padding: 10px 12px;
    border: 1px solid var(--color-border-lighter);
    border-radius: var(--border-radius-large);
    background: var(--color-bg-card);
    transition: border-color var(--duration-fast) var(--ease-standard), background-color var(--duration-fast) var(--ease-standard);

    &.is-needs_confirmation { border-color: var(--el-color-warning-light-5); background: var(--el-color-warning-light-9); }
    &.is-manual_review { border-color: var(--el-color-danger-light-5); background: var(--el-color-danger-light-9); }

    &.is-dragging { opacity: 0.45; }

    &.is-drop-before::before,
    &.is-drop-after::after {
      content: '';
      position: absolute;
      left: 8px;
      right: 8px;
      height: 2px;
      border-radius: 2px;
      background: var(--el-color-primary);
      pointer-events: none;
    }
    &.is-drop-before::before { top: -5px; }
    &.is-drop-after::after { bottom: -5px; }
  }

  .bubble-drag {
    flex: none;
    width: 14px;
    margin: 2px -6px 0 -6px;
    display: inline-flex;
    align-items: center;
    justify-content: center;
    color: var(--color-text-placeholder);
    cursor: grab;
    user-select: none;
    transition: color var(--duration-fast) var(--ease-standard);

    &:hover { color: var(--color-primary); }
    &:active { cursor: grabbing; }

    .el-icon { font-size: 14px; }
  }

  .bubble-index {
    flex: none;
    width: 22px;
    height: 22px;
    margin-top: 1px;
    border-radius: 50%;
    background: var(--el-color-primary-light-9);
    color: var(--color-primary);
    font-size: 12px;
    font-weight: 600;
    display: grid;
    place-items: center;
  }

  .bubble-body {
    flex: 1;
    min-width: 0;
  }

  .bubble-head {
    display: flex;
    align-items: center;
    gap: 6px;
    margin-bottom: 4px;
  }

  .bubble-method {
    font-size: 12px;
    font-weight: 500;
    padding: 1px 6px;
    border-radius: var(--border-radius-small);
    background: var(--el-fill-color);
    color: var(--color-text-regular);
    font-family: ui-monospace, SFMono-Regular, Consolas, 'Courier New', monospace;
  }

  .bubble-flag {
    font-size: 12px;
    line-height: 18px;
    padding: 0 6px;
    border-radius: 999px;

    &.is-dynamic { background: var(--el-color-info-light-9); color: var(--color-text-secondary); }
    &.is-confirm { background: var(--el-color-warning-light-8); color: var(--el-color-warning-dark-2); }
    &.is-review { background: var(--el-color-danger-light-8); color: var(--el-color-danger-dark-2); }
  }

  .bubble-tools {
    position: absolute;
    top: 6px;
    right: 8px;
    z-index: 2;
    display: inline-flex;
    align-items: center;
    gap: 2px;
    padding: 0 2px;
    border-radius: 6px;
    background: var(--color-bg-card);
    opacity: 0;
    transition: opacity var(--duration-fast) var(--ease-standard);

    .el-button + .el-button { margin-left: 0; }
  }

  .bubble:hover .bubble-tools,
  .bubble:focus-within .bubble-tools,
  .bubble-tools.is-visible { opacity: 1; }

  .bubble-actions {
    display: inline-flex;
    align-items: center;
    gap: 2px;
  }

  .bubble-insert-btn {
    font-size: 12px;
    padding: 0 2px;

    .el-icon { font-size: 12px; margin-right: 1px; }
  }

  .bubble-text {
    font-size: 14px;
    line-height: 1.6;
    color: var(--color-text-primary);
    word-break: break-word;
    border-radius: 6px;

    &.is-editable {
      cursor: text;
      margin: -2px -6px;
      padding: 2px 6px;
      transition: background-color var(--duration-fast) var(--ease-standard);

      &:hover { background: var(--color-bg-hover); }
    }
  }

  .bubble-param {
    background: var(--el-color-primary-light-8);
    color: var(--el-color-primary-dark-2);
    border-radius: 4px;
    padding: 0 4px;
    font-weight: 500;
    transition: background-color var(--duration-fast) var(--ease-standard);

    &.is-pickable {
      display: inline-flex;
      align-items: center;
      gap: 1px;
      cursor: pointer;
      border-bottom: 1px dashed var(--el-color-primary-light-3);

      .param-caret { font-size: 10px; opacity: 0.7; }
      &:hover { background: var(--el-color-primary-light-5); }

      /* 推测结果：暖色 + 虚线下划线，提示需要确认 */
      &.is-guessed {
        background: var(--el-color-warning-light-8);
        color: var(--el-color-warning-dark-2);
        border-bottom-color: var(--el-color-warning);

        &:hover { background: var(--el-color-warning-light-5); }
      }
    }
  }

  .bubble-blank {
    color: var(--color-text-placeholder);
  }

  .bubble-method-label {
    font-size: 12px;
    line-height: 18px;
    padding: 0 6px;
    border-radius: 999px;
    background: var(--el-color-primary-light-9);
    color: var(--el-color-primary-dark-2);
  }

  .bubble-form {
    margin-top: 6px;
    display: flex;
    flex-wrap: wrap;
    gap: 4px 6px;

    .form-row {
      display: inline-flex;
      align-items: center;
      gap: 4px;
      font-size: 12px;
      line-height: 20px;
      padding: 0 8px 0 4px;
      border: 1px solid var(--color-border-lighter);
      border-radius: 999px;
      background: var(--color-bg-card);
      color: var(--color-text-regular);
    }

    .form-type {
      padding: 0 5px;
      border-radius: 999px;
      background: var(--el-fill-color);
      color: var(--color-text-secondary);
    }

    .form-invalid {
      font-size: 12px;
      color: var(--el-color-warning-dark-2);
    }
  }

  .bubble-issues {
    margin-top: 4px;
    font-size: 12px;
    line-height: 1.6;
    color: var(--el-color-warning-dark-2);
    display: flex;
    flex-direction: column;
  }

  .bubble-add {
    align-self: flex-start;
  }

  .bubble-ctx-btn {
    width: 20px;
    height: 20px;
    padding: 0;
    margin: 0;
    color: var(--color-text-secondary);

    .el-icon { font-size: 13px; }

    &.has-context { color: var(--el-color-primary); }
  }

  .bubble-flag.is-context {
    background: var(--el-color-primary-light-9);
    color: var(--el-color-primary);
  }

  .bubble-context-preview {
    display: flex;
    align-items: flex-start;
    gap: 6px;
    margin-top: 6px;
    padding: 5px 8px;
    border-radius: var(--border-radius-base);
    background: var(--el-color-primary-light-9);
    font-size: 12px;
    line-height: 1.5;
    color: var(--color-text-regular);

    &.is-editable { cursor: pointer; }

    .ctx-label {
      flex: none;
      color: var(--el-color-primary);
      font-weight: 600;
    }
    .ctx-text {
      flex: 1;
      min-width: 0;
      white-space: pre-wrap;
      word-break: break-word;
      color: var(--color-text-secondary);
    }
  }

  .bubble-context-box {
    margin-top: 6px;
    padding: 8px;
    border: 1px dashed var(--el-color-primary-light-5);
    border-radius: var(--border-radius-base);
    background: var(--el-color-primary-light-9);

    .ctx-head {
      display: flex;
      align-items: center;
      justify-content: space-between;
      gap: 8px;
      margin-bottom: 6px;
      font-size: 12px;
      color: var(--color-text-secondary);
    }
    .ctx-title { font-weight: 600; color: var(--color-text-regular); }
    .ctx-count {
      flex: none;
      font-variant-numeric: tabular-nums;
      color: var(--color-text-placeholder);
      &.is-over { color: var(--el-color-danger); }
    }
    .ctx-input { width: 100%; }
  }
}
</style>

<!-- 候选下拉挂在页面根节点下，样式不能 scoped -->
<style lang="scss">
.param-pick {
  font-size: 13px;
  color: var(--color-text-regular);

  .pick-title {
    margin-bottom: 8px;
    font-size: 12px;
    color: var(--color-text-secondary);

    code {
      padding: 0 4px;
      border-radius: var(--border-radius-small);
      background: var(--el-color-warning-light-8);
      color: var(--el-color-warning-dark-2);
      font-weight: 600;
    }
    .pick-hint { margin-left: 4px; }
  }

  .pick-list {
    display: flex;
    flex-direction: column;
    gap: 4px;
    max-height: 240px;
    overflow: auto;
  }

  .pick-option {
    display: flex;
    align-items: center;
    gap: 8px;
    width: 100%;
    padding: 7px 10px;
    border: 1px solid var(--color-border-lighter);
    border-radius: var(--border-radius-base);
    background: var(--color-bg-card);
    text-align: left;
    cursor: pointer;
    font: inherit;
    transition: border-color var(--duration-fast) var(--ease-standard), background-color var(--duration-fast) var(--ease-standard);

    &:hover { border-color: var(--el-color-primary-light-5); background: var(--el-color-primary-light-9); }

    &.is-current {
      border-color: var(--el-color-primary-light-5);
      background: var(--el-color-primary-light-9);
      cursor: default;
    }

    .pick-var { font-weight: 600; color: var(--color-text-primary); word-break: break-all; }
    .pick-value {
      flex: 1;
      min-width: 0;
      overflow: hidden;
      text-overflow: ellipsis;
      white-space: nowrap;
      color: var(--color-text-secondary);
      font-family: ui-monospace, SFMono-Regular, Consolas, 'Courier New', monospace;
      font-size: 12px;
    }
    .pick-source {
      flex: none;
      font-size: 12px;
      color: var(--color-text-placeholder);
    }
  }

  .pick-custom {
    display: flex;
    gap: 6px;
    margin-top: 8px;
    padding-top: 8px;
    border-top: 1px dashed var(--color-border-lighter);
  }

  .pick-error {
    margin-top: 6px;
    font-size: 12px;
    color: var(--el-color-danger);
  }
}
</style>
