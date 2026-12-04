<template>
  <div v-if="notes.length" class="optimize-notes">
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
import { computed } from 'vue'
import type { NlpOptimizeResult } from '@/api/nlp'
import type { BubbleStep } from '@/utils/stepBubbles'

/**
 * AI 优化结果的四类说明：已参数化 / 建议确认 / 提示 / 待确认。
 * 只负责展示；哪一步待确认由 steps 的状态决定，文案规则与创建页、详情页共用。
 */
const props = defineProps<{
  result?: Pick<NlpOptimizeResult, 'appliedParameters' | 'guessedParameters' | 'suggestions' | 'warnings'> | null
  steps?: BubbleStep[]
  /** 尚未确认的推测参数（由候选状态实时给出；不传时退回优化结果里的原始列表） */
  guessed?: string[]
}>()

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
}
</style>
