<template>
  <div class="step-bubbles">
    <div v-if="!modelValue.length" class="bubbles-empty">{{ emptyText }}</div>
    <div
      v-for="(step, index) in modelValue"
      :key="step.id"
      class="bubble"
      :class="'is-' + step.status"
    >
      <span class="bubble-index">{{ index + 1 }}</span>
      <div class="bubble-body">
        <div class="bubble-head">
          <span class="bubble-method">{{ step.method }}</span>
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
              <mark v-if="seg.type === 'parameter'" class="bubble-param">{{ seg.text }}</mark>
              <template v-else>{{ seg.text }}</template>
            </template>
          </template>
          <span v-else class="bubble-blank">（空步骤，保存时会被忽略）</span>
        </div>

        <div v-if="step.issues.length" class="bubble-issues">
          <span v-for="(issue, ii) in step.issues" :key="ii">{{ issue }}</span>
        </div>
      </div>
    </div>
    <el-button v-if="editable" link type="primary" class="bubble-add" @click="add">+ 添加步骤</el-button>
  </div>
</template>

<script setup lang="ts">
import { ref } from 'vue'
import { ArrowUp, ArrowDown, Delete } from '@element-plus/icons-vue'
import { tokenizeInstruction, normalizeInstruction, moveStep, isDynamicInstruction, type BubbleStep } from '@/utils/stepBubbles'

/**
 * 结构化步骤的气泡列表：每个气泡一个逻辑操作，展示 Midscene 操作类型，参数变量高亮。
 * 可编辑（改指令 / 上下移 / 删除 / 新增），编辑结果通过 v-model 回传；
 * 气泡里的指令就是 NLP 文本里的一行，调用方用 stepsToNlp 合成文本。
 */
const props = withDefaults(defineProps<{
  modelValue: BubbleStep[]
  editable?: boolean
  emptyText?: string
}>(), {
  editable: true,
  emptyText: '暂无步骤',
})

const emit = defineEmits<{ (e: 'update:modelValue', v: BubbleStep[]): void }>()

const editingId = ref<string | null>(null)
let addSeq = 0

const tokenize = tokenizeInstruction
const isDynamic = isDynamicInstruction

const applyEdit = (id: string, text: string) => {
  emit('update:modelValue', props.modelValue.map(s => (s.id === id ? { ...s, instruction: normalizeInstruction(text) } : s)))
}

const move = (index: number, offset: number) => {
  emit('update:modelValue', moveStep(props.modelValue, index, index + offset))
}

const remove = (index: number) => {
  emit('update:modelValue', props.modelValue.filter((_, i) => i !== index))
}

const add = () => {
  const step: BubbleStep = {
    id: `manual-${Date.now().toString(36)}-${addSeq++}`,
    method: 'aiAct',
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
  display: flex;
  flex-direction: column;
  gap: 8px;

  .bubbles-empty {
    font-size: 13px;
    color: var(--color-text-secondary);
    padding: 8px 0;
  }

  .bubble {
    display: flex;
    gap: 10px;
    padding: 10px 12px;
    border: 1px solid var(--color-border-lighter);
    border-radius: var(--border-radius-large);
    background: var(--color-bg-card);

    &.is-needs_confirmation { border-color: var(--el-color-warning-light-5); background: var(--el-color-warning-light-9); }
    &.is-manual_review { border-color: var(--el-color-danger-light-5); background: var(--el-color-danger-light-9); }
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
    transition: opacity 0.15s;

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
      transition: background-color 0.15s;

      &:hover { background: var(--color-bg-hover); }
    }
  }

  .bubble-param {
    background: var(--el-color-primary-light-8);
    color: var(--el-color-primary-dark-2);
    border-radius: 4px;
    padding: 0 4px;
    font-weight: 500;
  }

  .bubble-blank {
    color: var(--color-text-placeholder);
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
