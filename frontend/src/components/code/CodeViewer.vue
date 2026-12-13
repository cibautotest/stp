<template>
  <div class="code-viewer" :class="{ 'is-lint': lint }" :style="{ height }">
    <div ref="containerRef" class="code-shell"></div>
    <!-- 占位符点击卡片（传入 placeholderResolution 时启用）：挂到 body，点弹层外任意位置 / 滚动 / Esc 关闭 -->
    <Teleport to="body">
      <div
        v-if="popover.visible"
        ref="popoverEl"
        class="cv-popover"
        :style="{ left: popover.left + 'px', top: popover.top + 'px' }"
      >
        <PlaceholderPopover v-if="popoverName !== null" :names="[popoverName]" :resolution="placeholderResolution" :environment-name="environmentName" :can-rewrite="editable" @rewrite="onRewrite" />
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
import { ref, watch, onMounted, onBeforeUnmount } from 'vue'
import { EditorView, basicSetup } from 'codemirror'
import { EditorState } from '@codemirror/state'
import { javascript, javascriptLanguage } from '@codemirror/lang-javascript'
import { yaml, yamlLanguage } from '@codemirror/lang-yaml'
import type { Language } from '@codemirror/language'
import { linter, lintGutter, type Diagnostic } from '@codemirror/lint'
import { analyzeScript } from '@/utils/script-diagnostics'
import PlaceholderPopover from '@/components/common/PlaceholderPopover.vue'
import VariablePickerDialog from '@/components/common/VariablePickerDialog.vue'
import { codeTheme } from './code-theme'
import { placeholderExtension, refreshPlaceholderResolution, placeholderCompletion, placeholderAcceptKeymap } from './placeholder-extension'
import { useAnchoredPopover } from '@/composables/useAnchoredPopover'
import type { PlaceholderResolution } from '@/types'
import { rewritePlaceholder } from '@/utils/placeholder'
import type { JsonValue } from '@/utils/variableTree'

/**
 * 代码查看/编辑器（CodeMirror 6 + 设计令牌深色主题 + 语法高亮）
 * - 默认只读；editable 时可编辑并通过 v-model:code 双向同步草稿内容
 * - lint 时启用行内诊断（波浪线 + 侧栏标记），诊断规则见 utils/script-diagnostics
 * - 传入 placeholderResolution 时启用 `${name}` 高亮 / 悬停 / 点击解析链（与 PlaceholderEditor 同一插件）
 * - 外部 code 变化（如保存后回写）时增量刷新文档
 */
const props = withDefaults(defineProps<{
  code?: string
  height?: string
  editable?: boolean
  lint?: boolean
  language?: 'typescript' | 'yaml' | 'text'
  /** 传入即启用占位符扩展（null = 暂无解析结果，仅高亮为"无来源"） */
  placeholderResolution?: PlaceholderResolution | null
  /** 当前环境的嵌套变量树；传入即启用 `${` 内逐级补全（仅可编辑时有意义） */
  variables?: JsonValue | null
  environmentName?: string | null
}>(), {
  code: '',
  height: '420px',
  editable: false,
  lint: false,
  language: 'typescript',
  placeholderResolution: undefined,
  environmentName: null,
})

const languageExtension = () => {
  if (props.language === 'yaml') return yaml()
  if (props.language === 'text') return []
  return javascript({ typescript: true })
}

/** 当前语言对象：占位符联想挂到它的补全数据上，与语言自带的补全共存；纯文本无语言 */
const currentLanguage = (): Language | null => {
  if (props.language === 'yaml') return yamlLanguage
  if (props.language === 'text') return null
  return javascriptLanguage
}

// 点击弹层：data 为被点击的占位符名
const { el: popoverEl, state: popover, data: popoverName, open: openPopover, close: closePopover } = useAnchoredPopover<string>()

/** 解析链卡片的"改写"：把全文里的 `${name}` 换成 `${target}`（如补上 case. 前缀）；只读时不提供 */
const onRewrite = (name: string, target: string) => {
  if (!view || !props.editable) return
  emit('update:code', rewritePlaceholder(view.state.doc.toString(), name, target))
  closePopover()
}

const emit = defineEmits<{
  (e: 'update:code', value: string): void
  (e: 'update:cursor', pos: { line: number; column: number }): void
}>()

const containerRef = ref<HTMLElement>()
let view: EditorView | null = null

/** 行列 → 文档偏移（供 lint 诊断映射） */
const toOffset = (doc: EditorState['doc'], line: number, column: number): number => {
  const lineNo = Math.min(Math.max(line, 1), doc.lines)
  const info = doc.line(lineNo)
  return Math.min(info.from + Math.max(column - 1, 0), info.to)
}

/** 把纯函数诊断转换为 CodeMirror 诊断 */
const scriptLinter = (target: EditorView): Diagnostic[] => {
  const doc = target.state.doc
  return analyzeScript(doc.toString()).map(issue => {
    const from = toOffset(doc, issue.line, issue.column)
    const rawTo = toOffset(doc, issue.line, issue.endColumn)
    return {
      from,
      to: Math.max(rawTo, from + 1),
      severity: issue.severity,
      message: issue.message,
      source: issue.code,
    } as Diagnostic
  })
}

// ── 全景选择器（联想列表里"展示全部变量…"）──
const pickerVisible = ref(false)
let pickerRange: { view: EditorView; from: number; to: number } | null = null

const openPicker = (target: EditorView, range: { from: number; to: number }) => {
  pickerRange = { view: target, from: range.from, to: range.to }
  pickerVisible.value = true
}

/** 选中叶子：用完整路径替换占位符内容（含已输入的片段），并补右括号 */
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
    // 占位符联想补全（传入 variables 即启用）：Tab 接受候选必须排在默认键位之前
    ...(props.variables !== undefined ? [placeholderAcceptKeymap] : []),
    basicSetup,
    languageExtension(),
    ...(props.variables !== undefined
      ? [placeholderCompletion(() => props.variables, currentLanguage(), {
        onShowAll: props.editable ? openPicker : undefined,
      })]
      : []),
    codeTheme,
    // 编辑模式开放输入；只读模式锁定
    ...(props.editable ? [] : [EditorState.readOnly.of(true), EditorView.editable.of(false)]),
    // 占位符扩展：宿主传入 placeholderResolution 即启用
    ...(props.placeholderResolution !== undefined ? [placeholderExtension({
      resolution: () => props.placeholderResolution,
      onClick: (name, v, from) => {
        const coords = v.coordsAtPos(from)
        if (!coords) return
        openPopover(name, coords)
      },
    })] : []),
    // 诊断：行内波浪线 + 侧栏标记
    ...(props.lint ? [lintGutter(), linter(scriptLinter, { delay: 300 })] : []),
    // 草稿双向同步（v-model:code）与光标位置上报
    EditorView.updateListener.of((v) => {
      if (v.docChanged) emit('update:code', v.state.doc.toString())
      if (v.selectionSet || v.docChanged) {
        const head = v.state.selection.main.head
        const line = v.state.doc.lineAt(head)
        emit('update:cursor', { line: line.number, column: head - line.from + 1 })
      }
    }),
  ],
})

let resizeObserver: ResizeObserver | null = null

onMounted(() => {
  if (containerRef.value) {
    view = new EditorView({
      state: createState(props.code || ''),
      parent: containerRef.value,
    })
    // 容器从隐藏切到可见（页签切换）时重新测量，避免布局塌陷；尺寸变化时同时收起弹层，避免残留
    resizeObserver = new ResizeObserver(() => { closePopover(); view?.requestMeasure() })
    resizeObserver.observe(containerRef.value)
  }
})

// 解析结果 / 变量树变化 → 占位符重新着色
watch(() => [props.placeholderResolution, props.variables] as const, () => {
  view?.dispatch({ effects: refreshPlaceholderResolution.of(null) })
}, { deep: true })

watch(() => props.code, (next) => {
  if (!view) return
  const current = view.state.doc.toString()
  if (next !== current) {
    view.dispatch({ changes: { from: 0, to: current.length, insert: next || '' } })
  }
})

/** 定位到指定行并选中整行（供问题面板跳转） */
const gotoLine = (line: number) => {
  if (!view) return
  const target = Math.min(Math.max(line, 1), view.state.doc.lines)
  const info = view.state.doc.line(target)
  view.dispatch({
    selection: { anchor: info.from, head: info.to },
    scrollIntoView: true,
  })
  view.focus()
}

defineExpose({ gotoLine })

onBeforeUnmount(() => {
  resizeObserver?.disconnect()
  resizeObserver = null
  view?.destroy()
  view = null
})
</script>

<style scoped>
.code-viewer {
  position: relative;
  overflow: hidden;
  border-radius: 8px;
  border: 1px solid var(--color-border-base);
}
.code-shell {
  height: 100%;
}
.cv-popover {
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
.code-viewer.is-lint {
  border-radius: 0;
  border: none;
}
.code-viewer :deep(.cm-editor) {
  height: 100%;
  font-size: 13px;
}
.code-viewer :deep(.cm-scroller) {
  font-family: Consolas, 'Courier New', monospace;
  line-height: 1.7;
}
</style>
