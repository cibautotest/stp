<template>
  <div class="json-var-editor">
    <div class="jve-toolbar">
      <span class="jve-status" :class="{ 'is-error': !!error }">
        <template v-if="error">JSON 语法错误：{{ error }}</template>
        <template v-else-if="summary">已解析 {{ summary }}</template>
        <template v-else>输入 JSON 对象</template>
      </span>
      <div class="jve-actions">
        <el-button size="small" link type="primary" :disabled="disabled || !!error" @click="format">格式化</el-button>
        <el-button size="small" link type="primary" :disabled="disabled" @click="resetToValue">重置</el-button>
      </div>
    </div>
    <div ref="containerRef" class="jve-container" :style="{ height }" />
  </div>
</template>

<script setup lang="ts">
import { ref, shallowRef, computed, watch, onMounted, onBeforeUnmount } from 'vue'
import { EditorView, basicSetup } from 'codemirror'
import { EditorState } from '@codemirror/state'
import { json, jsonParseLinter } from '@codemirror/lang-json'
import { linter, lintGutter } from '@codemirror/lint'
import { countLeaves, type JsonValue } from '@/utils/variableTree'

/**
 * JSON 变量编辑器（CodeMirror 6 + JSON 语法高亮 + 行内语法诊断）。
 * - 受控文本：v-model 为 JSON 文本；每次输入先尝试 JSON.parse，成功才 emit 解析后的对象
 * - 语法错误时 emit('update:error', 消息)，由宿主禁用保存 / 禁止切换视图
 * - 工具栏提供"格式化"（2 空格缩进）与"重置"（丢弃本地改动，回到外部传入的文本）
 */
const props = withDefaults(defineProps<{
  modelValue: string
  height?: string
  disabled?: boolean
}>(), {
  height: '420px',
  disabled: false,
})

const emit = defineEmits<{
  (e: 'update:modelValue', value: string): void
  (e: 'update:parsed', value: JsonValue | null): void
  (e: 'update:error', value: string | null): void
}>()

const containerRef = ref<HTMLElement>()
const error = ref<string | null>(null)
// 递归类型 JsonValue 经 ref 深度解包会触发 TS2589，这里只在整体替换时更新，使用 shallowRef
const parsed = shallowRef<JsonValue | null>(null)
let view: EditorView | null = null

const summary = computed(() => {
  if (!parsed.value || typeof parsed.value !== 'object' || Array.isArray(parsed.value)) return ''
  const leaves = countLeaves(parsed.value)
  return `对象，${leaves} 个叶子变量`
})

/** 解析文本：成功返回对象，失败返回原因 */
const parseText = (text: string): { ok: true; value: JsonValue } | { ok: false; reason: string } => {
  const trimmed = (text || '').trim()
  if (!trimmed) return { ok: true, value: {} }
  try {
    return { ok: true, value: JSON.parse(trimmed) as JsonValue }
  } catch (e) {
    return { ok: false, reason: (e as Error).message }
  }
}

const applyParsed = (text: string) => {
  const result = parseText(text)
  if (result.ok) {
    error.value = null
    parsed.value = result.value
    emit('update:parsed', result.value)
    emit('update:error', null)
  } else {
    error.value = result.reason
    emit('update:error', result.reason)
  }
}

const createState = (doc: string) => EditorState.create({
  doc,
  extensions: [
    basicSetup,
    json(),
    // 语法诊断：行内波浪线 + 侧栏标记（与宿主的状态文案互补）
    lintGutter(),
    linter(jsonParseLinter(), { delay: 200 }),
    EditorState.tabSize.of(2),
    ...(props.disabled ? [EditorState.readOnly.of(true), EditorView.editable.of(false)] : []),
    EditorView.updateListener.of((v) => {
      if (!v.docChanged) return
      const text = v.state.doc.toString()
      emit('update:modelValue', text)
      applyParsed(text)
    }),
  ],
})

onMounted(() => {
  if (!containerRef.value) return
  view = new EditorView({ state: createState(props.modelValue || '{}'), parent: containerRef.value })
  applyParsed(props.modelValue || '{}')
})

watch(() => props.modelValue, (next) => {
  if (!view) return
  const cur = view.state.doc.toString()
  if ((next ?? '') !== cur) {
    view.dispatch({ changes: { from: 0, to: cur.length, insert: next ?? '' } })
    applyParsed(next ?? '')
  }
})

const format = () => {
  if (!view) return
  const text = view.state.doc.toString()
  const result = parseText(text)
  if (!result.ok) return
  const pretty = JSON.stringify(result.value, null, 2)
  view.dispatch({ changes: { from: 0, to: text.length, insert: pretty } })
}

/** 丢弃本地改动，回到外部当前值（外部值非法时格式化为空对象） */
const resetToValue = () => {
  if (!view) return
  const result = parseText(props.modelValue || '{}')
  const text = result.ok ? JSON.stringify(result.value, null, 2) : (props.modelValue || '{}')
  view.dispatch({ changes: { from: 0, to: view.state.doc.length, insert: text } })
}

defineExpose({ format, getText: () => view?.state.doc.toString() ?? '' })

onBeforeUnmount(() => {
  view?.destroy()
  view = null
})
</script>

<style scoped lang="scss">
.json-var-editor {
  border: 1px solid var(--color-border-base);
  border-radius: 6px;
  overflow: hidden;
  background: var(--color-bg-card);
}
.jve-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 6px 10px;
  border-bottom: 1px solid var(--color-border-lighter);
  background: var(--color-bg-card);
}
.jve-status {
  font-size: 12px;
  color: var(--color-text-secondary);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  &.is-error { color: var(--color-danger); }
}
.jve-actions { display: flex; gap: 4px; flex: 0 0 auto; }
.jve-container {
  :deep(.cm-editor) { height: 100%; font-size: 13px; }
  :deep(.cm-scroller) { font-family: Consolas, 'Courier New', monospace; line-height: 1.7; }
}
</style>
