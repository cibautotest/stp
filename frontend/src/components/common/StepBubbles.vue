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
        <div class="bubble-head">
          <!-- 操作类型未知（method 为空，如已落库的用例描述）时不显示类型标签 -->
          <span v-if="step.method" class="bubble-method" :title="METHOD_LABELS[step.method] || ''">{{ step.method }}</span>
          <span v-if="step.method === FORM_FILL_METHOD" class="bubble-method-label">{{ METHOD_LABELS[FORM_FILL_METHOD] }}</span>
          <span v-if="isDynamic(step.instruction)" class="bubble-flag is-dynamic">动态</span>
          <span v-if="step.status === 'needs_confirmation'" class="bubble-flag is-confirm">待确认</span>
          <span v-else-if="step.status === 'manual_review'" class="bubble-flag is-review">需人工检查</span>
          <span v-if="editable" class="bubble-actions">
            <el-button link size="small" :disabled="index === 0" title="上移" @click="move(index, -1)">
              <el-icon><ArrowUp /></el-icon>
            </el-button>
            <el-button link size="small" :disabled="index === modelValue.length - 1" title="下移" @click="move(index, 1)">
              <el-icon><ArrowDown /></el-icon>
            </el-button>
            <el-button link size="small" type="danger" title="删除此步骤" @click="remove(index)">
              <el-icon><Delete /></el-icon>
            </el-button>
          </span>
        </div>

        <el-input
          v-if="editingId === step.id"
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
          @click="editable && (editingId = step.id)"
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
import { onBeforeUnmount, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { ArrowUp, ArrowDown, Delete, Rank } from '@element-plus/icons-vue'
import {
  tokenizeInstruction, normalizeInstruction, moveStep, dropStep, isDynamicInstruction,
  formFillRows, METHOD_LABELS, FORM_FILL_METHOD, FORM_FILL_TYPE_LABELS, isFormFillInstruction,
  type BubbleStep, type DropPosition,
} from '@/utils/stepBubbles'
import type { ParameterPicker } from '@/composables/useParameterCandidates'

/**
 * 结构化步骤的气泡列表：每个气泡一个逻辑操作，展示 Midscene 操作类型，参数变量高亮。
 * 可编辑（改指令 / 上下移 / 删除 / 新增），编辑结果通过 v-model 回传；
 * 气泡里的指令就是 NLP 文本里的一行，调用方用 stepsToNlp 合成文本。
 * 传入 picker 后，推测出来的参数可以点击换成其它候选或自定义变量。
 */
const props = withDefaults(defineProps<{
  modelValue: BubbleStep[]
  editable?: boolean
  emptyText?: string
  /** 推测参数的候选（不传则参数只高亮、不可切换） */
  picker?: ParameterPicker
}>(), {
  editable: true,
  emptyText: '暂无步骤',
})

const emit = defineEmits<{ (e: 'update:modelValue', v: BubbleStep[]): void }>()

const editingId = ref<string | null>(null)
let addSeq = 0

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

onBeforeUnmount(() => window.removeEventListener('mouseup', onReadyMouseUp))

const remove = (index: number) => {
  emit('update:modelValue', props.modelValue.filter((_, i) => i !== index))
}

const add = () => {
  const step: BubbleStep = {
    id: `manual-${Date.now().toString(36)}-${addSeq++}`,
    // 现有气泡都不知道操作类型时（已落库的用例描述），新增的步骤同样不标
    method: props.modelValue.some(s => s.method) ? 'aiAct' : '',
    instruction: '',
    status: 'optimized',
    issues: [],
    source: 'manual',
  }
  emit('update:modelValue', [...props.modelValue, step])
  editingId.value = step.id
}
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

  .bubble-actions {
    margin-left: auto;
    display: inline-flex;
    gap: 2px;
    opacity: 0;
    transition: opacity var(--duration-fast) var(--ease-standard);

    .el-button + .el-button { margin-left: 0; }
  }

  .bubble:hover .bubble-actions,
  .bubble:focus-within .bubble-actions { opacity: 1; }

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
