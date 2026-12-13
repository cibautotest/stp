import { Decoration, EditorView, hoverTooltip, keymap, type DecorationSet } from '@codemirror/view'
import { StateField, StateEffect, type EditorState, type Extension } from '@codemirror/state'
import { autocompletion, acceptCompletion, startCompletion, type Completion, type CompletionContext, type CompletionSource } from '@codemirror/autocomplete'
import type { Language } from '@codemirror/language'
import type { PlaceholderResolution } from '@/types'
import type { JsonValue } from '@/utils/variableTree'
import {
  scanPlaceholders,
  placeholderQueryAt,
  suggestPaths,
  insertTextFor,
  placeholderStatusOf,
  placeholderReasonOf,
  type PathCandidate,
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
/** 补全源的可选行为 */
export interface PlaceholderCompletionOptions {
  /**
   * 在联想列表最前面加一项"展示全部变量…"：点击时不插入文本，而是回调宿主打开全景选择器。
   * range 是占位符**内容**区间（`${` 之后到光标），宿主用它整段替换成完整路径。
   */
  onShowAll?: (view: EditorView, range: { from: number; to: number }) => void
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
export function placeholderCompletion(
  getVariables: () => JsonValue | null | undefined,
  language?: Language | null,
  options?: PlaceholderCompletionOptions,
): Extension {
  const source: CompletionSource = (ctx: CompletionContext) => {
    const line = ctx.state.doc.lineAt(ctx.pos)
    const hit = placeholderQueryAt(line.text.slice(0, ctx.pos - line.from))
    if (!hit) return null
    const candidates = suggestPaths(getVariables(), hit, 12)
    const showAll = options?.onShowAll
    if (!candidates.length && !showAll) return null
    const items: Completion[] = candidates.map((c: PathCandidate) => ({
      label: c.label,
      // 候选类型一栏直接显示"用例变量 / 环境变量"（带来源的变量树下），其余沿用变量 / 数组 / 对象
      type: c.source ? VARIABLE_SOURCE_LABEL[c.source] : c.kind === 'leaf' ? '变量' : c.kind === 'array' ? '数组' : '对象',
      detail: c.kind === 'leaf' ? (c.value && c.value.length > 40 ? `${c.value.slice(0, 40)}…` : c.value ?? '（空值）') : c.path,
      // 与语言自带补全并列时排在前面：光标在 `${` 内时用户要的几乎总是变量路径
      boost: 1,
      apply(view, _completion, from, to) {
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
    return { from: line.from + hit.from, to: ctx.pos, options: items, filter: false }
  }
  return language ? language.data.of({ autocomplete: source }) : autocompletion({ override: [source] })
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
