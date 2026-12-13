<template>
  <div v-if="notes.length || newItems.length" class="optimize-notes">
    <!-- 建议参数化：现有变量里还没有的取值，AI 建议做成新变量；由用户决定加到用例变量还是执行环境 -->
    <div v-if="newItems.length" class="note-row is-new">
      <span class="note-label">建议参数化</span>
      <el-radio-group v-model="target" size="small" class="new-target">
        <el-radio-button label="case">加到用例变量</el-radio-button>
        <el-radio-button label="env" :disabled="!envAvailable" :title="envAvailable ? '' : '请先选择执行环境'">加到执行环境</el-radio-button>
      </el-radio-group>
      <div class="new-item" v-for="item in newItems" :key="item.text">
        <el-tag size="small" type="info" effect="plain">{{ item.text }}</el-tag>
        <span class="new-arrow">改为</span>
        <code class="new-var">${{ '{' + target + '.' + item.name + '}' }}</code>
        <span v-if="item.reason" class="new-reason">{{ item.reason }}</span>
        <el-button v-if="item.state !== 'done'" link type="primary" size="small" :loading="item.state === 'saving'" @click="addParameter(item)">
          {{ target === 'case' ? '加入用例变量' : '加入执行环境' }}
        </el-button>
        <span v-else class="new-done">已加入</span>
      </div>
    </div>
    <div v-for="note in notes" :key="note.label" class="note-row" :class="{ 'is-warn': note.warn }">
      <span class="note-label">{{ note.label }}</span>
      <template v-if="note.tags?.length">
        <el-tag v-for="name in note.tags" :key="name" size="small" :type="note.warn ? 'warning' : 'primary'" effect="plain">{{ name }}</el-tag>
      </template>
      <span v-if="note.text">{{ note.text }}</span>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import type { NlpOptimizeNewParameter, NlpOptimizeResult } from '@/api/nlp'
import type { BubbleStep } from '@/utils/stepBubbles'

/**
 * AI 优化结果的说明：建议参数化（环境里还没有的取值）/ 已参数化 / 建议确认 / 提示 / 待确认。
 * 只负责展示；哪一步待确认由 steps 的状态决定，文案规则与创建页、详情页共用。
 * "加入"由调用方执行：加到用例变量只改页面草稿（随用例保存），加到执行环境写环境变量；两者都会改写步骤，
 * 成功后回调 markParameterAdded。新变量默认加到用例变量（这类取值通常是本用例特有的数据）。
 */
const props = defineProps<{
  result?: Pick<NlpOptimizeResult, 'appliedParameters' | 'guessedParameters' | 'suggestions' | 'warnings' | 'newParameters'> | null
  steps?: BubbleStep[]
  /** 尚未确认的推测参数（由候选状态实时给出；不传时退回优化结果里的原始列表） */
  guessed?: string[]
  /** 是否可选"加到执行环境"（未选择环境时不可选） */
  envAvailable?: boolean
}>()

const emit = defineEmits<{
  /** 用户点击"加入"：target 为 case（用例变量，页面草稿）或 env（执行环境） */
  (e: 'add-parameter', item: NlpOptimizeNewParameter, target: 'case' | 'env'): void
}>()

/** 新变量加到哪一边：默认用例变量 */
const target = ref<'case' | 'env'>('case')

interface NewView extends NlpOptimizeNewParameter { state: 'idle' | 'saving' | 'done' }
const newStates = ref(new Map<string, 'saving' | 'done'>())
const newItems = computed<NewView[]>(() => (props.result?.newParameters ?? [])
  .filter(i => i && i.text && i.name)
  .map(i => ({ ...i, state: newStates.value.get(i.text) ?? 'idle' })))

const addParameter = (item: NewView) => {
  newStates.value.set(item.text, 'saving')
  emit('add-parameter', item, target.value)
}

/** 调用方写入成功后回调：该项显示为"已加入" */
const markParameterAdded = (text: string) => newStates.value.set(text, 'done')
/** 调用方写入失败时回调：恢复为可再次点击 */
const resetParameterAdding = (text: string) => newStates.value.delete(text)
defineExpose({ markParameterAdded, resetParameterAdding })

interface Note {
  label: string
  warn: boolean
  tags?: string[]
  text?: string
}

const notes = computed<Note[]>(() => {
  const r = props.result
  const out: Note[] = []
  if (r?.appliedParameters?.length) out.push({ label: '已参数化', warn: false, tags: r.appliedParameters })
  const guessed = props.guessed ?? (r?.guessedParameters ?? [])
  if (guessed.length) {
    out.push({ label: '待确认参数', warn: true, tags: guessed, text: '是推测结果，点击步骤里的变量可换成其它候选或自定义' })
  }
  if (r?.suggestions?.length) {
    out.push({ label: '建议确认', warn: true, text: `以下数据可能需要改成参数，如需请在步骤中手动写为 \${变量名}：${r.suggestions.join('；')}` })
  }
  if (r?.warnings?.length) out.push({ label: '提示', warn: true, text: r.warnings.join('；') })
  const pending = (props.steps || []).filter(s => s.status === 'needs_confirmation' || s.status === 'manual_review').length
  if (pending > 0) out.push({ label: '待确认', warn: true, text: `有 ${pending} 步存在信息缺口，请核对后再使用` })
  return out
})
</script>

<style lang="scss" scoped>
.optimize-notes {
  margin-top: 10px;
}

.note-row {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 6px;
  font-size: 12px;
  line-height: 1.6;
  color: var(--color-text-regular);

  &.is-warn { color: var(--el-color-warning-dark-2); }

  .note-label {
    flex: none;
    font-weight: 500;
    line-height: 20px;
    padding: 0 6px;
    border-radius: var(--border-radius-small);
    background: var(--el-fill-color);
    color: var(--color-text-secondary);
  }

  &.is-warn .note-label { background: var(--el-color-warning-light-9); }

  &.is-new {
    align-items: flex-start;

    .note-label { line-height: 24px; }
  }

  .new-item {
    display: flex;
    align-items: center;
    flex-wrap: wrap;
    gap: 6px;
    min-height: 24px;
    line-height: 22px;
    animation: stp-fade-in var(--transition-base, 0.2s ease);

    + .new-item { margin-top: 4px; }
  }

  .new-arrow, .new-reason, .new-done { color: var(--color-text-secondary); }
  .new-reason::before { content: '（'; }
  .new-reason::after { content: '）'; }

  .new-var {
    padding: 0 5px;
    border-radius: var(--border-radius-small);
    background: var(--el-fill-color);
    font-family: var(--font-family-mono, ui-monospace, Consolas, monospace);
    font-size: 12px;
    color: var(--color-primary);
  }

  .new-done { color: var(--el-color-success); }
}

@keyframes stp-fade-in {
  from { opacity: 0; transform: translateY(-2px); }
  to { opacity: 1; transform: none; }
}
</style>
