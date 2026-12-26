import { Decoration, EditorView, hoverTooltip, keymap, ViewPlugin, type DecorationSet, type ViewUpdate } from '@codemirror/view'
import { StateField, StateEffect, type EditorState, type Extension } from '@codemirror/state'
import { autocompletion, acceptCompletion, closeCompletion, startCompletion, type Completion, type CompletionContext, type CompletionSource } from '@codemirror/autocomplete'
import type { Language } from '@codemirror/language'
import type { PlaceholderResolution } from '@/types'
import type { JsonValue } from '@/utils/variableTree'
import {
  scanPlaceholders,
  placeholderQueryAt,
  suggestPaths,
  searchVariableCandidates,
  insertTextFor,
  placeholderStatusOf,
  placeholderReasonOf,
  type PathCandidate,
  type VariableSourcePrefix,
  SHOW_ALL_LABEL,
  VARIABLE_SOURCE_LABEL,
} from '@/utils/placeholder'

/**
 * CodeMirror 6 占位符扩展（PlaceholderEditor 与 CodeViewer 共用）：
 * - `${路径}` 整段高亮：有值蓝 / 取不到值黄 / 不可用之红（语法非法、引用对象或数组）；
 * - 悬停：一行摘要"将替换为 …（来源）"或具体原因；
 * - 点击：回调 onClick(name, view, from)，由宿主组件弹出解析链卡片。
 * 解析结果变化时宿主 dispatch `refreshPlaceholderResolution` 重新装饰。
 */
/** 首弹联想顶部搜索框的共享状态（补全源读取，搜索框 DOM 写入） */
export interface PlaceholderSearchState {
  /** 搜索关键字：非空时在全部变量叶子中模糊匹配 */
  keyword: string
  /** 当前是否有占位符补全结果（控制搜索框显隐） */
  active: boolean
  /** 当前结果中第一项可插入候选（搜索框回车直接插入） */
  first: Completion | null
}

/** 补全源的可选行为 */
export interface PlaceholderCompletionOptions {
  /**
   * 在联想列表最前面加一项"展示全部变量…"：点击时不插入文本，而是回调宿主打开全景选择器。
   * range 是占位符**内容**区间（`${` 之后到光标），宿主用它整段替换成完整路径。
   */
  onShowAll?: (view: EditorView, range: { from: number; to: number }) => void
  /** 内部使用：首弹联想顶部搜索框的状态 */
  search?: PlaceholderSearchState
}

export interface PlaceholderExtensionOptions {
  /** 来源分析结果（getter，宿主传响应式取值函数） */
  resolution: () => PlaceholderResolution | null | undefined
  /** 点击占位符 */
  onClick?: (name: string, view: EditorView, from: number) => void
}

interface TokenRange { name: string; from: number; to: number }

/** 解析结果变化 → 重新装饰 */
export const refreshPlaceholderResolution = StateEffect.define<null>()

/** 占位符状态：ok 有值 / unresolved 取不到值 / invalid 不可用 */
export const placeholderStatusFor = (name: string, resolution: PlaceholderResolution | null | undefined) =>
  placeholderStatusOf(name, resolution)

const allTokens = (state: EditorState): TokenRange[] => {
  const out: TokenRange[] = []
  for (let i = 1; i <= state.doc.lines; i++) {
    const line = state.doc.line(i)
    for (const t of scanPlaceholders(line.text)) {
      if (t.type === 'placeholder') out.push({ name: t.name as string, from: line.from + t.from, to: line.from + t.to })
    }
  }
  return out
}

const tokenAt = (state: EditorState, pos: number): TokenRange | null => {
  const line = state.doc.lineAt(pos)
  for (const t of scanPlaceholders(line.text)) {
    if (t.type !== 'placeholder') continue
    const from = line.from + t.from
    const to = line.from + t.to
    if (pos >= from && pos <= to) return { name: t.name as string, from, to }
  }
  return null
}

export function placeholderExtension(options: PlaceholderExtensionOptions): Extension {
  const build = (state: EditorState): DecorationSet => {
    const resolution = options.resolution()
    const ranges = allTokens(state).map((t) =>
      Decoration.mark({ class: `cm-placeholder-token is-${placeholderStatusFor(t.name, resolution)}` }).range(t.from, t.to))
    return Decoration.set(ranges)
  }

  const field = StateField.define<DecorationSet>({
    create: build,
    update(deco, tr) {
      if (tr.docChanged || tr.effects.some((e) => e.is(refreshPlaceholderResolution))) return build(tr.state)
      return deco
    },
    provide: (f) => EditorView.decorations.from(f),
  })

  const theme = EditorView.baseTheme({
    '.cm-placeholder-token': {
      cursor: 'pointer',
      borderRadius: '3px',
      padding: '0 1px',
      textDecoration: 'underline',
      textDecorationStyle: 'dotted',
    },
    '.cm-placeholder-token.is-ok': { backgroundColor: 'color-mix(in srgb, var(--color-primary) 18%, transparent)' },
    '.cm-placeholder-token.is-unresolved': { backgroundColor: 'color-mix(in srgb, var(--color-warning) 22%, transparent)' },
    '.cm-placeholder-token.is-invalid': { backgroundColor: 'color-mix(in srgb, var(--color-danger) 24%, transparent)' },
    '.cm-placeholder-token:hover': { filter: 'brightness(0.95)' },
  })

  const hover = hoverTooltip((view, pos) => {
    const token = tokenAt(view.state, pos)
    if (!token) return null
    const resolution = options.resolution()
    const status = placeholderStatusFor(token.name, resolution)
    const source = resolution?.sources?.[token.name]
    const envName = resolution?.environmentName ? ` ${resolution.environmentName}` : ''
    const sourceText = source === 'case' ? '用例变量'
      : source === 'env' ? `环境变量${envName}` : source === 'override' ? '执行时传入' : ''
    const value = resolution?.values?.[token.name]
    const dom = document.createElement('div')
    dom.className = 'cm-placeholder-hover'
    dom.textContent = status === 'ok'
      ? `\${${token.name}} 将替换为 ${value}（${sourceText}）`
      : `\${${token.name}}：${placeholderReasonOf(token.name, resolution)}（点击查看详情）`
    return { pos: token.from, end: token.to, above: true, create: () => ({ dom }) }
  }, { hideOnChange: true })

  const clickHandler = EditorView.domEventHandlers({
    click(event, view) {
      if (!options.onClick) return false
      const pos = view.posAtCoords({ x: event.clientX, y: event.clientY })
      if (pos === null) return false
      const token = tokenAt(view.state, pos)
      if (!token) return false
      options.onClick(token.name, view, token.from)
      return true
    },
  })

  return [field, theme, hover, clickHandler]
}

/**
 * 占位符联想补全：光标处于未闭合的 `${` 内时，按已输入的路径前缀逐级给出候选
 * （当前环境的嵌套变量树，由宿主通过 getVariables 提供）。
 * - 选中对象节点自动补 "." 并继续、数组节点补 "[" 列出下标、叶子自动闭合 "}"；
 * - `Tab` / `Enter` 接受候选（`Tab` 在无候选时保持原有缩进行为），`Esc` 关闭，`Ctrl+Space` 手动触发。
 *
 * 接入方式由 `language` 决定：
 * - 有语言对象（TypeScript / YAML）：挂到该语言的补全数据上，与语言**自带**的补全**共存**
 *   （如 TypeScript 的标识符 / 成员提示）——两套提示同时存在，占位符候选排在前面；
 * - 无语言（纯文本）：只能用 `override`，效果等同（纯文本本来没有别的补全）。
 */
/**
 * 联想候选项携带的来源字段（用例变量 / 环境变量）。
 * CodeMirror 的 Completion.type 只决定图标 class，不会把文字渲染到列表里；
 * 来源标签改由 addToOptions 读取本字段渲染，避免两套变量同名时看不出区别。
 */
export interface PlaceholderCompletionItem extends Completion {
  source?: VariableSourcePrefix
}

/** 渲染来源标签节点；无来源的候选项（纯环境变量树、"展示全部变量…"）不渲染 */
export function renderCompletionSourceTag(completion: Completion): Node | null {
  const source = (completion as PlaceholderCompletionItem).source
  if (!source) return null
  const tag = document.createElement('span')
  tag.className = `cm-completionSource is-${source}`
  tag.textContent = VARIABLE_SOURCE_LABEL[source]
  return tag
}

/** 来源标签样式：与 PlaceholderInput 联想下拉里的来源标签同色系 */
const completionSourceTheme = EditorView.baseTheme({
  '.cm-tooltip.cm-tooltip-autocomplete .cm-completionSource': {
    marginLeft: '6px',
    padding: '0 5px',
    borderRadius: '3px',
    fontSize: '11px',
    lineHeight: '16px',
    whiteSpace: 'nowrap',
  },
  '.cm-completionSource.is-case': {
    backgroundColor: 'color-mix(in srgb, var(--color-success) 18%, transparent)',
    color: 'var(--color-success)',
  },
  '.cm-completionSource.is-env': {
    backgroundColor: 'color-mix(in srgb, var(--color-info) 16%, transparent)',
    color: 'var(--color-text-secondary)',
  },
})

const SEARCH_CANDIDATE_LIMIT = 50

/** 候选的详情文案：叶子显示截断后的取值，容器显示完整路径 */
const candidateDetail = (c: PathCandidate): string =>
  c.kind === 'leaf' ? (c.value && c.value.length > 40 ? `${c.value.slice(0, 40)}…` : c.value ?? '（空值）') : c.path

/** 占位符联想的补全源（独立导出便于单测：不含 DOM / EditorView 依赖） */
export function placeholderCompletionSource(
  getVariables: () => JsonValue | null | undefined,
  options?: PlaceholderCompletionOptions,
): CompletionSource {
  const search = options?.search
  return (ctx: CompletionContext) => {
    const line = ctx.state.doc.lineAt(ctx.pos)
    const hit = placeholderQueryAt(line.text.slice(0, ctx.pos - line.from))
    const keyword = (search?.keyword ?? '').trim()
    if (search) {
      search.active = false
      search.first = null
    }
    if (!hit) return null
    const searching = !!keyword
    const candidates = searching
      ? searchVariableCandidates(getVariables(), keyword, SEARCH_CANDIDATE_LIMIT)
      : suggestPaths(getVariables(), hit, 12)
    const showAll = options?.onShowAll
    if (!candidates.length && !showAll && !searching) return null
    const items: PlaceholderCompletionItem[] = candidates.map((c: PathCandidate) => ({
      label: c.label,
      source: c.source,
      detail: candidateDetail(c),
      // 与语言自带补全并列时排在前面：光标在 `${` 内时用户要的几乎总是变量路径
      boost: 1,
      apply(view, _completion, from, to) {
        if (searching) {
          // 搜索态：结果可能是任意深度的完整路径，整段替换 `${` 之后的内容
          const start = placeholderContentStart(view, from)
          const next = view.state.sliceDoc(to, to + 1)
          const insert = next === '}' ? c.path : `${c.path}}`
          view.dispatch({
            changes: { from: start, to, insert },
            selection: { anchor: start + insert.length },
          })
          return
        }
        const next = view.state.sliceDoc(to, to + 1)
        let insert = insertTextFor(c, hit)
        if (insert.endsWith('}') && next === '}') insert = insert.slice(0, -1)
        view.dispatch({
          changes: { from, to, insert },
          selection: { anchor: from + insert.length },
        })
        // 对象补完 "."、数组补完 "[" 后自动弹下一级候选（等价于用户又敲了一个字符），
        // 否则选完中间节点补全就断了，用户得删掉分隔符重打才能继续。
        if (insert.endsWith('.') || insert.endsWith('[')) {
          setTimeout(() => { if (view.hasFocus) startCompletion(view) }, 0)
        }
      },
    }))
    if (searching && !candidates.length) {
      items.push({
        label: '没有匹配的变量',
        detail: '换一个变量名或关键字试试',
        boost: 0,
        apply() {},
      })
    }
    if (showAll) {
      items.unshift({
        label: SHOW_ALL_LABEL,
        type: 'keyword',
        detail: '搜索并浏览当前环境的全部变量',
        boost: 2,
        apply(view, _completion, from, to) {
          // 该候选不做文本替换：把"占位符内容区间"交给宿主打开全景选择器
          showAll(view, { from: placeholderContentStart(view, from), to })
        },
      })
    }
    if (search) {
      search.active = true
      // 跳过"展示全部变量…"（boost 2）与"没有匹配"提示（boost 0），只取真正可插入的叶子候选
      search.first = items.find((item) => item.boost === 1) ?? null
    }
    return { from: line.from + hit.from, to: ctx.pos, options: items, filter: false }
  }
}

/** 首弹联想顶部搜索框样式（弹窗挂在编辑器容器内，baseTheme 可命中） */
const placeholderSearchTheme = EditorView.baseTheme({
  '.cm-tooltip-autocomplete': { minWidth: '260px' },
  '.cm-placeholder-search': {
    padding: '6px 8px',
    borderBottom: '1px solid var(--color-border-lighter, #e4e7ed)',
  },
  '.cm-placeholder-search-input': {
    width: '100%',
    boxSizing: 'border-box',
    height: '26px',
    padding: '0 8px',
    border: '1px solid var(--color-border-base, #dcdfe6)',
    borderRadius: '4px',
    background: 'var(--color-bg-card, #fff)',
    color: 'var(--color-text-primary, #303133)',
    fontSize: '12px',
    outline: 'none',
  },
  '.cm-placeholder-search-input:focus': {
    borderColor: 'var(--el-color-primary, #409eff)',
  },
  '.cm-placeholder-search-input::placeholder': {
    color: 'var(--color-text-placeholder, #a8abb2)',
  },
})

/**
 * `${` 首弹联想弹窗顶部的变量名模糊搜索框：
 * 在 CodeMirror 自动补全弹窗（.cm-tooltip-autocomplete）最上方注入一个输入框，
 * 输入时写入共享搜索状态并重新触发补全（保留输入框焦点）；回车插入第一项可插入候选，Esc 关闭。
 * 弹窗关闭 / 焦点回到编辑器时自动清空搜索词。
 */
export function placeholderSearchBox(search: PlaceholderSearchState): Extension {
  return [
    ViewPlugin.fromClass(class {
      private header: HTMLElement | null = null
      private input: HTMLInputElement | null = null
      private scheduled = false
      private destroyed = false
      private readonly view: EditorView

      constructor(view: EditorView) {
        this.view = view
        this.sync()
        this.schedule()
      }

      update(update: ViewUpdate) {
        // 焦点回到编辑器：清空搜索词并按当前输入重新联想
        if (update.focusChanged && this.view.hasFocus && search.keyword) {
          search.keyword = ''
          if (this.input) this.input.value = ''
          startCompletion(this.view)
        }
        this.sync()
        this.schedule()
      }

      destroy() {
        this.destroyed = true
        this.header?.remove()
        this.header = null
        this.input = null
      }

      /** DOM 变更（弹窗创建 / 移除）发生在同一帧稍后，补一次微任务同步 */
      private schedule() {
        if (this.scheduled) return
        this.scheduled = true
        queueMicrotask(() => {
          this.scheduled = false
          if (!this.destroyed) this.sync()
        })
      }

      private clearKeyword() {
        search.keyword = ''
        search.first = null
        if (this.input) this.input.value = ''
      }

      private ensureHeader() {
        if (this.header) return
        const wrap = document.createElement('div')
        wrap.className = 'cm-placeholder-search'
        const input = document.createElement('input')
        input.type = 'text'
        input.className = 'cm-placeholder-search-input'
        input.placeholder = '搜索变量名或变量值…'
        input.autocomplete = 'off'
        input.spellcheck = false
        wrap.append(input)
        // 阻止事件冒泡到 CodeMirror 弹窗（否则点击会被当成选择候选项 / 快捷键被编辑器截获）
        wrap.addEventListener('mousedown', (e) => e.stopPropagation())
        input.addEventListener('keydown', (e) => {
          e.stopPropagation()
          if (e.key === 'Escape') {
            e.preventDefault()
            closeCompletion(this.view)
            this.view.focus()
            return
          }
          if (e.key === 'Enter') {
            e.preventDefault()
            this.applyFirst()
          }
        })
        input.addEventListener('input', () => {
          search.keyword = input.value
          // 重新查询补全：选项列表就地刷新，弹窗与搜索框保持挂载、焦点不丢
          startCompletion(this.view)
        })
        this.header = wrap
        this.input = input
      }

      /** 回车：插入当前结果里的第一项可插入候选 */
      private applyFirst() {
        const first = search.first
        if (!first || typeof first.apply !== 'function') return
        const head = this.view.state.selection.main.head
        const line = this.view.state.doc.lineAt(head)
        const hit = placeholderQueryAt(line.text.slice(0, head - line.from))
        if (!hit) return
        first.apply(this.view, first, line.from + hit.from, head)
        closeCompletion(this.view)
        this.view.focus()
      }

      private sync() {
        if (this.destroyed) return
        const tip = this.view.dom.querySelector<HTMLElement>('.cm-tooltip-autocomplete')
        if (!tip) {
          this.header?.remove()
          search.keyword = ''
          search.active = false
          search.first = null
          if (this.input) this.input.value = ''
          return
        }
        if (!search.active) {
          this.header?.remove()
          if (search.keyword || search.first) this.clearKeyword()
          return
        }
        this.ensureHeader()
        if (this.header && this.header.parentElement !== tip) {
          tip.insertBefore(this.header, tip.firstChild)
          this.view.requestMeasure()
        }
      }
    }),
    placeholderSearchTheme,
  ]
}

export function placeholderCompletion(
  getVariables: () => JsonValue | null | undefined,
  language?: Language | null,
  options?: PlaceholderCompletionOptions,
): Extension {
  const search: PlaceholderSearchState = { keyword: '', active: false, first: null }
  const source = placeholderCompletionSource(getVariables, { ...options, search })
  // 标签（位置 50）之后、详情（位置 80）之前插入来源标签
  const addToOptions = [{ position: 70, render: renderCompletionSourceTag }]
  // 有语言时补全源挂到该语言的补全数据上，与语言自带补全共存；纯文本只能用 override。
  // 两种情况都要显式带 autocompletion 配置：PlaceholderEditor 用的 minimalSetup 不含补全插件，
  // 只挂 language.data 不会弹出下拉；多份配置由 CodeMirror 合并（addToOptions 拼接）。
  const completion = autocompletion(language ? { addToOptions } : { override: [source], addToOptions })
  return [
    ...(language ? [language.data.of({ autocomplete: source })] : []),
    completion,
    completionSourceTheme,
    // 可编辑场景（宿主提供"展示全部变量…"）才注入首弹搜索框
    ...(options?.onShowAll ? [placeholderSearchBox(search)] : []),
  ]
}

/**
 * 求当前占位符"内容起点"（`${` 之后的位置）：补全区间只覆盖正在输入的片段，
 * 而全景选择器要插入完整路径，必须从 `${` 之后整段替换，否则会拼出 `${贷款[0].贷款[0].姓名`。
 */
export function placeholderContentStart(view: EditorView, segFrom: number): number {
  const windowStart = Math.max(0, segFrom - 300)
  const before = view.state.sliceDoc(windowStart, segFrom)
  const open = before.lastIndexOf('${')
  if (open < 0) return segFrom
  if (open > 0 && before[open - 1] === '$') return segFrom
  return windowStart + open + 2
}

/**
 * `Tab` 接受候选的键位。CodeMirror 键位按"越靠前优先级越高"处理，
 * 宿主必须把它放在默认键位（minimalSetup / basicSetup）**之前**；无候选时回落到原有的 Tab 缩进。
 */
export const placeholderAcceptKeymap: Extension = keymap.of([{ key: 'Tab', run: acceptCompletion }])
