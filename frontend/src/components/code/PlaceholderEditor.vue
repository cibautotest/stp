<template>
  <div ref="containerRef" class="placeholder-editor" :class="{ 'is-disabled': disabled || readonly }" :style="{ minHeight: minHeight }">
    <!-- 点击占位符弹出的解析链卡片：挂到 body，点弹层外任意位置 / 滚动 / Esc 关闭 -->
    <Teleport to="body">
      <div
        v-if="popover.visible"
        ref="popoverEl"
        class="pe-popover"
        :style="{ left: popover.left + 'px', top: popover.top + 'px' }"
      >
        <PlaceholderPopover v-if="popoverName !== null" :names="[popoverName]" :resolution="resolution" :environment-name="environmentName" @rewrite="onRewrite" />
      </div>
    </Teleport>
    <!-- 联想列表里"展示全部变量…"打开的全景选择器 -->
    <VariablePickerDialog
      v-model="pickerVisible"
      :variables="variables"
      :environment-name="environmentName"
      @pick="onPickPath"
    />
  </div>
</template>

<script setup lang="ts">
import { ref, computed, watch, onMounted, onBeforeUnmount } from 'vue'
import { EditorView, minimalSetup } from 'codemirror'
import { EditorState } from '@codemirror/state'
import { yaml, yamlLanguage } from '@codemirror/lang-yaml'
import { javascript, javascriptLanguage } from '@codemirror/lang-javascript'
import type { Language } from '@codemirror/language'
import PlaceholderPopover from '@/components/common/PlaceholderPopover.vue'
import VariablePickerDialog from '@/components/common/VariablePickerDialog.vue'
import { placeholderExtension, refreshPlaceholderResolution, placeholderCompletion, placeholderAcceptKeymap } from './placeholder-extension'
import { useAnchoredPopover } from '@/composables/useAnchoredPopover'
import type { PlaceholderResolution } from '@/types'
import { rewritePlaceholder } from '@/utils/placeholder'
import type { JsonValue } from '@/utils/variableTree'

/**
 * 占位符感知编辑器（CodeMirror 6，轻量配置）：替代 NLP / YAML 的 textarea。
 * - `${路径}` 高亮（有值蓝 / 取不到值黄 / 不可用红）、悬停摘要、点击弹出解析链卡片；
 *   卡片点弹层外任意位置、滚动、按 Esc 即关闭；
 * - 传入 variables（当前环境的嵌套变量树）时启用联想补全：在未闭合的 `${` 内逐级给出候选，
 *   对象自动续 "."、数组自动续 "["、叶子自动闭合 "}"，`Esc` 关闭，`Ctrl+Space` 手动触发；
 * - v-model / v-model:value 双向同步；readonly / disabled / placeholder / minRows 对齐原 textarea 用法；
 * - 解析结果（resolution）变化时实时重新着色。
 */
const props = withDefaults(defineProps<{
  /** v-model（与 v-model:value 二选一，同时存在时以 value 优先） */
  modelValue?: string
  value?: string
  language?: 'text' | 'yaml' | 'typescript'
  readonly?: boolean
  disabled?: boolean
  placeholder?: string
  /** 最小行数（映射为最小高度） */
  minRows?: number
  resolution?: PlaceholderResolution | null
  environmentName?: string | null
  /** 当前环境的嵌套变量树；不传（undefined）则不启用补全 */
  variables?: JsonValue | null
}>(), {
  modelValue: '',
  value: undefined,
  language: 'text',
  readonly: false,
  disabled: false,
  placeholder: '',
  minRows: 4,
  resolution: null,
  environmentName: null,
})

const emit = defineEmits<{
  (e: 'update:modelValue', value: string): void
  (e: 'update:value', value: string): void
  (e: 'change', value: string): void
}>()

const current = () => props.value !== undefined ? props.value : props.modelValue
const minHeight = computed(() => `${Math.max(props.minRows, 1) * 24 + 14}px`)

const containerRef = ref<HTMLElement>()
let view: EditorView | null = null
let resizeObserver: ResizeObserver | null = null

// 点击弹层：data 为被点击的占位符名
const { el: popoverEl, state: popover, data: popoverName, open: openPopover, close: closePopover } = useAnchoredPopover<string>()

const languageExtension = () => {
  if (props.language === 'yaml') return yaml()
  if (props.language === 'typescript') return javascript({ typescript: true, jsx: false })
  return []
}

/** 当前语言对象：占位符联想挂到它的补全数据上，与语言自带的补全共存；纯文本无语言 */
const currentLanguage = (): Language | null => {
  if (props.language === 'yaml') return yamlLanguage
  if (props.language === 'typescript') return javascriptLanguage
  return null
}

// ── 全景选择器（联想列表里"展示全部变量…"）──
const pickerVisible = ref(false)
/** 待插入区间：打开弹窗时记下编辑器视图与占位符内容区间 */
let pickerRange: { view: EditorView; from: number; to: number } | null = null

/** 补全源回调：记录插入位置并打开弹窗（非编辑态不会触发） */
const openPicker = (target: EditorView, range: { from: number; to: number }) => {
  pickerRange = { view: target, from: range.from, to: range.to }
  pickerVisible.value = true
}

/** 选中叶子：用完整路径替换占位符内容（含已输入的片段），并补右括号 */
/** 解析链卡片的"改写"：把全文里的 `${name}` 换成 `${target}`（如补上 case. 前缀）；只读 / 禁用时忽略 */
const onRewrite = (name: string, target: string) => {
  if (!view || props.readonly || props.disabled) return
  const text = view.state.doc.toString()
  const next = rewritePlaceholder(text, name, target)
  if (next === text) return
  view.dispatch({ changes: { from: 0, to: text.length, insert: next } })
  closePopover()
}

const onPickPath = (path: string) => {
  const pending = pickerRange
  pickerRange = null
  if (!pending || !view || pending.view !== view) return
  const doc = view.state.doc
  const from = Math.min(pending.from, doc.length)
  const to = Math.min(pending.to, doc.length)
  const next = to < doc.length ? view.state.sliceDoc(to, to + 1) : ''
  const insert = next === '}' ? path : `${path}}`
  view.dispatch({ changes: { from, to, insert }, selection: { anchor: from + insert.length } })
  view.focus()
}

const createState = (doc: string) => EditorState.create({
  doc,
  extensions: [
    // Tab 接受候选：必须排在默认键位之前
    ...(props.variables !== undefined ? [placeholderAcceptKeymap] : []),
    minimalSetup,
    EditorView.lineWrapping,
    languageExtension(),
    EditorState.tabSize.of(2),
    ...(props.readonly || props.disabled ? [EditorState.readOnly.of(true), EditorView.editable.of(false)] : []),
    EditorView.contentAttributes.of({ 'aria-label': props.placeholder || 'placeholder-editor' }),
    placeholderExtension({
      resolution: () => props.resolution,
      onClick: (name, v, from) => {
        if (name === '__escape__') { closePopover(); return }
        const coords = v.coordsAtPos(from)
        if (!coords) return
        openPopover(name, coords)
      },
    }),
    ...(props.variables !== undefined
      ? [placeholderCompletion(() => props.variables, currentLanguage(), {
        onShowAll: props.readonly || props.disabled ? undefined : openPicker,
      })]
      : []),
    EditorView.updateListener.of((v) => {
      if (v.docChanged) {
        closePopover()
        const text = v.state.doc.toString()
        emit('update:modelValue', text)
        emit('update:value', text)
        emit('change', text)
      }
    }),
  ],
})

onMounted(() => {
  if (!containerRef.value) return
  view = new EditorView({ state: createState(current() || ''), parent: containerRef.value })
  // 容器尺寸变化（含被 v-show 隐藏、对话框关闭、页签切换）：重新测量并收起弹层，避免弹层残留在页面上
  resizeObserver = new ResizeObserver(() => { closePopover(); view?.requestMeasure() })
  resizeObserver.observe(containerRef.value)
})

watch(() => current(), (next) => {
  if (!view) return
  const cur = view.state.doc.toString()
  if ((next ?? '') !== cur) view.dispatch({ changes: { from: 0, to: cur.length, insert: next ?? '' } })
})

// 解析结果变化 → 实时重新着色
watch(() => [props.resolution, props.variables] as const, () => {
  view?.dispatch({ effects: refreshPlaceholderResolution.of(null) })
}, { deep: true })

watch(() => props.disabled || props.readonly, () => {
  if (!view) return
  const text = view.state.doc.toString()
  closePopover()
  view.destroy()
  view = new EditorView({ state: createState(text), parent: containerRef.value! })
})

onBeforeUnmount(() => {
  resizeObserver?.disconnect()
  resizeObserver = null
  view?.destroy()
  view = null
})

defineExpose({ focus: () => view?.focus(), getText: () => view?.state.doc.toString() ?? '' })
</script>

<style scoped lang="scss">
.placeholder-editor {
  position: relative;
  width: 100%;
  border: 1px solid var(--color-border-base);
  border-radius: 4px;
  background: var(--color-bg-card);
  font-size: 13px;
  transition: border-color var(--duration-base) var(--ease-standard), box-shadow var(--duration-base) var(--ease-standard);
  &:hover { border-color: var(--color-border-base); }
  &:focus-within { border-color: var(--el-color-primary); }
  &.is-disabled { background: var(--color-bg-page); border-color: var(--color-border-base); }
  :deep(.cm-editor) { height: 100%; min-height: inherit; }
  :deep(.cm-scroller) {
    font-family: inherit;
    line-height: 24px;
    padding: 6px 10px;
    overflow: auto;
    min-height: inherit;
  }
  :deep(.cm-content) { min-height: inherit; }
  :deep(.cm-line) { padding: 0; }
  :deep(.cm-placeholder) { color: var(--color-text-placeholder); }
}
.pe-popover {
  position: fixed;
  z-index: 9999;
  width: max-content;
  max-width: min(420px, calc(100vw - 16px));
  background: var(--color-bg-card);
  border: 1px solid var(--color-border-base);
  border-radius: 6px;
  padding: 10px 12px;
  box-shadow: var(--shadow-dark);
  max-height: 70vh;
  overflow: auto;
}
</style>
