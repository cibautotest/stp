import type { Page } from 'playwright'
import { evaluateInPage } from '../recorder/dump-collector.js'

/**
 * 表单批量填写（结构化任务 formFill）。
 *
 * 设计要点（对应 improvement/js_input_imp.md 的"禁止简单 DOM 赋值式自动化"约束）：
 * - 先识别再操作：页内脚本只负责"给每个控件起名字"（label / placeholder / aria-label / name /
 *   表单项标签 / 表格行首文字）和"读取实际状态"，不直接改 value。
 * - 动作交给 Playwright 原生操作（fill / selectOption / check / uncheck / click），走真实输入事件，
 *   受控组件（React / Vue）的状态能正常同步。
 * - 唯一匹配才操作；一个字段对上多个控件、或找不到可操作控件，不盲目填写，记为待确认。
 * - 先把所有唯一匹配的字段填完，再把待确认的字段一次性报告给调用方。
 * - 每个字段独立容错；填完后重新读取页面状态校验。
 *
 * 步骤描述格式（平台 NLP 优化产出，NLP 模式也按它识别）：
 *   批量填写：输入[姓名]=张三；选择[用户类型]=企业用户；勾选[协议]；单选[性别]=男
 * YAML 格式（YAML 模式的自定义步骤，与 uploadFile 等并列）：
 *   - formFill:
 *       - { type: input, field: 姓名, value: 张三 }
 *       - { type: select, field: 用户类型, value: 企业用户 }
 */

export type FormFillType = 'input' | 'select' | 'check' | 'uncheck' | 'radio'

export interface FormFillAction {
  type: FormFillType
  field: string
  value: string
}

export type FormFillPendingReason =
  | 'not_found'        // 页面上没有控件的名字能对上这个字段
  | 'ambiguous'        // 对上了多个可操作控件，不能随便挑一个
  | 'not_interactive'  // 唯一对上的控件不可见或被禁用
  | 'value_not_found'  // 控件找到了，但要选的值 / 选项不存在
  | 'action_failed'    // 操作或结果校验失败（detail 说明原因）

export interface FormFillPending {
  type: FormFillType
  field: string
  value: string
  reason: FormFillPendingReason
  /** 候选控件的名字或候选项，供用户确认 */
  candidates: string[]
  detail?: string
}

export interface FormFillFilled {
  type: FormFillType
  field: string
  value: string
  /** exact = 控件名字与字段完全一致；contains = 唯一一个名字互相包含的控件；visual = 页面上匹配不到，改由 Midscene 视觉操作完成 */
  matchedBy: 'exact' | 'contains' | 'visual'
}

export interface FormFillResult {
  filled: FormFillFilled[]
  pending: FormFillPending[]
  durationMs: number
}

/** 页面访问桥：生产环境走 Playwright 页内脚本；单测里换成假实现 */
export interface FormFillBridge {
  collect: (kind: string, seed: number) => Promise<ControlCandidate[]>
  read: (key: number) => Promise<any>
  clear: (keys: number[]) => Promise<void>
}

export interface FormFillOptions {
  /**
   * 字段在页面上匹配不到（包括需要点开再选的自定义下拉框）或填写没生效时，改由 Midscene 视觉操作完成；
   * 返回 true 表示已完成。不提供时保持原行为：匹配不上的字段留在 pending 里。
   */
  visualFallback?: (pending: FormFillPending) => Promise<boolean>
  bridge?: FormFillBridge
}

/** 回退给 Midscene 的指令：字段名和取值原样带入 */
export function visualFallbackPrompt(action: FormFillAction): string {
  switch (action.type) {
    case 'input': return `在「${action.field}」输入框中输入「${action.value}」`
    case 'select': return `在「${action.field}」下拉框中选择「${action.value}」`
    case 'check': return `勾选「${action.field}」复选框`
    case 'uncheck': return `取消勾选「${action.field}」复选框`
    case 'radio': return `在「${action.field}」中选择「${action.value}」`
  }
}

export const FORM_FILL_PREFIX = '批量填写'

const TYPE_ALIASES: Record<string, FormFillType> = {
  input: 'input', text: 'input', textarea: 'input',
  select: 'select', option: 'select',
  check: 'check', checkbox: 'check',
  uncheck: 'uncheck', uncheckbox: 'uncheck',
  radio: 'radio',
}
const WORD_OF: Record<FormFillType, string> = {
  input: '输入', select: '选择', check: '勾选', uncheck: '取消勾选', radio: '单选',
}
const TYPE_OF_WORD: Record<string, FormFillType> = {
  输入: 'input', 选择: 'select', 勾选: 'check', 取消勾选: 'uncheck', 单选: 'radio',
}
const ACTION_RE = /^(输入|选择|勾选|取消勾选|单选)\[(.+?)\](?:=(.*))?$/
/** 取值里又出现"动作[字段]"：多半是逗号分隔的多个字段被写进了同一个取值 */
const ACTION_WORD_RE = /(输入|选择|勾选|取消勾选|单选)\[/
/** 行首的「批量填写：」，前面允许带程序加的【动态】/[动态] 标记（与后端、前端的识别一致） */
const PREFIX_RE = /^\s*(?:[【\[]动态[】\]]\s*)?批量填写\s*[：:]/

/** 这一行是不是"批量填写：…"步骤描述 */
export function isFormFillInstruction(line: string): boolean {
  return typeof line === 'string' && PREFIX_RE.test(line)
}

/** "批量填写：输入[姓名]=张三；勾选[协议]" → 动作列表；格式不对时抛错并指出是哪一段 */
export function parseFormFillInstruction(line: string): FormFillAction[] {
  const body = line.trim().replace(PREFIX_RE, '')
  const parts = body.split(/[；;]\s*/).map(s => s.trim()).filter(Boolean)
  if (parts.length === 0) throw new Error(`formFill 步骤描述为空：${line}`)
  return parts.map(part => {
    const m = part.match(ACTION_RE)
    if (!m) throw new Error(`formFill 步骤描述无法识别："${part}"（应形如 输入[字段]=值 / 选择[字段]=值 / 勾选[字段] / 单选[字段]=值）`)
    const value = (m[3] ?? '').trim()
    // 逗号分隔的多个字段会被当成前一个字段的取值原样填进页面，这里直接判为不合规
    if (ACTION_WORD_RE.test(value)) throw new Error(`formFill 步骤描述里"${m[2]}"的取值中出现了另一个动作："${value}"（多个字段请用「；」分隔）`)
    return { type: TYPE_OF_WORD[m[1]], field: m[2].trim(), value }
  })
}

const actionText = (a: FormFillAction) => `${WORD_OF[a.type]}[${a.field}]${a.value ? `=${a.value}` : ''}`

/** 动作列表 → 步骤描述（与 parseFormFillInstruction 互逆） */
export function formatFormFillInstruction(actions: FormFillAction[]): string {
  return `${FORM_FILL_PREFIX}：${actions.map(actionText).join('；')}`
}

/** YAML 里的 formFill 配置 → 动作列表。支持数组，或 { actions: [...] } */
export function parseFormFillItem(item: unknown): FormFillAction[] {
  const spec: any = (item as any)?.formFill
  const list: any[] = Array.isArray(spec) ? spec : Array.isArray(spec?.actions) ? spec.actions : []
  if (list.length === 0) throw new Error('formFill 步骤缺少动作列表（formFill 应为数组，或含 actions 数组）')
  return list.map((raw, index) => {
    const type = TYPE_ALIASES[String(raw?.type ?? '').trim().toLowerCase()]
    if (!type) throw new Error(`formFill 第 ${index + 1} 个动作类型不支持：${String(raw?.type)}（可用 input / select / check / uncheck / radio）`)
    const field = String(raw?.field ?? raw?.label ?? '').trim()
    if (!field) throw new Error(`formFill 第 ${index + 1} 个动作缺少 field`)
    return { type, field, value: String(raw?.value ?? '').trim() }
  })
}

// ── 页内脚本：给控件起名字 / 读状态。会被序列化后注入页面，不能引用模块里的变量 ──

function collectControls(arg: { kind: string; seed: number }): any[] {
  const doc: any = (globalThis as any).document
  const norm = (s: any) => String(s == null ? '' : s).replace(/\s+/g, '').replace(/[*＊:：]/g, '')
    .replace(/[（(]\s*必填\s*[)）]/g, '').toLowerCase()
  const show = (s: any) => String(s == null ? '' : s).replace(/\s+/g, ' ').replace(/[*＊]/g, '').replace(/\s*[:：]\s*$/, '')
    .replace(/[（(]\s*必填\s*[)）]/g, '').trim()
  const text = (el: any) => (el ? norm(el.textContent) : '')
  const textOf = (el: any) => (el ? show(el.textContent) : '')
  let scope: any[]
  if (arg.kind === 'select') scope = Array.from(doc.querySelectorAll('select'))
  else if (arg.kind === 'check') scope = Array.from(doc.querySelectorAll('input[type=checkbox]'))
  else if (arg.kind === 'radio') scope = Array.from(doc.querySelectorAll('input[type=radio]'))
  else scope = Array.from(doc.querySelectorAll('input, textarea'))
  const skipType = /^(hidden|checkbox|radio|file|submit|button|reset|image|range|color)$/i
  const allLabels: any[] = Array.from(doc.querySelectorAll('label'))
  const styleOf = (el: any) => doc.defaultView.getComputedStyle(el)
  const shown = (el: any) => {
    const rect = el.getBoundingClientRect()
    const style = styleOf(el)
    return rect.width >= 1 && rect.height >= 1 && style.visibility !== 'hidden' && style.display !== 'none'
  }
  // 能直接接收点击：可见，且没有被 CSS 禁掉点击或完全透明
  const clickable = (el: any) => {
    if (!shown(el)) return false
    const style = styleOf(el)
    return style.pointerEvents !== 'none' && style.opacity !== '0'
  }
  const out: any[] = []
  scope.forEach((el: any, index: number) => {
    if (arg.kind === 'text' && el.tagName === 'INPUT' && skipType.test(el.getAttribute('type') || 'text')) return
    // names / own 是归一化后的名字（用于匹配），labels / ownLabels 是对应的页面原文（用于展示给用户确认）
    const push = (normList: string[], labelList: string[], n: string, label: string) => {
      if (n && n.length <= 60 && normList.indexOf(n) < 0) { normList.push(n); labelList.push(label) }
    }
    const add = (normList: string[], labelList: string[], v: any) => push(normList, labelList, norm(v), show(v))
    const names: string[] = []
    const labels: string[] = []
    const own: string[] = []
    const ownLabels: string[] = []
    // radio：自己的 label 是"选项名"，分组名来自表单项标签或 name 属性；其它控件：label 就是字段名
    add(names, labels, el.getAttribute('aria-label'))
    const labelledBy = el.getAttribute('aria-labelledby')
    if (labelledBy) {
      const parts: any[] = labelledBy.split(/\s+/).map((id: string) => doc.getElementById(id))
      push(names, labels, parts.map(text).join(''), parts.map(textOf).join(' ').trim())
    }
    add(names, labels, el.getAttribute('placeholder'))
    add(names, labels, el.getAttribute('title'))
    add(names, labels, el.getAttribute('name'))
    add(names, labels, el.getAttribute('data-field'))
    const item = el.closest('fieldset, tr, .el-form-item, .ant-form-item, .arco-form-item, .form-group, .form-item, .field, li')
    if (item) {
      const labEls: any[] = Array.from(item.querySelectorAll('th, dt, legend, .el-form-item__label, .ant-form-item-label, .arco-form-item-label, .label'))
      // 同一个容器里有多个标签（如表格一行多列）时，只认文档顺序上离自己最近、且在自己前面的那一个
      const before = labEls.filter((lab: any) => (lab.compareDocumentPosition(el) & 4) !== 0)
      for (const lab of before.length ? [before[before.length - 1]] : labEls) add(names, labels, (lab as any).textContent)
    }
    for (const lab of allLabels) {
      const wraps = lab.contains(el)
      const points = !wraps && !!el.id && lab.htmlFor === el.id
      if (!wraps && !points) continue
      add(own, ownLabels, lab.textContent)
      if (arg.kind !== 'radio') add(names, labels, lab.textContent)
    }
    if (arg.kind === 'radio') {
      add(own, ownLabels, el.getAttribute('aria-label'))
      add(own, ownLabels, el.getAttribute('value'))
      add(own, ownLabels, el.nextElementSibling ? el.nextElementSibling.textContent : '')
    }
    // 组件库的复选框 / 单选框常把原生 input 缩成 0 尺寸或禁掉点击，真正的点击目标是外层 label
    const labelWrap = arg.kind !== 'text' ? el.closest('label') : null
    const direct = clickable(el)
    const viaLabel = !direct && !!labelWrap && clickable(labelWrap)
    const key = arg.seed * 1000 + index
    el.setAttribute('data-stp-ff', String(key))
    out.push({
      key,
      names,
      labels,
      own,
      ownLabels,
      visible: direct || viaLabel,
      // 只读 / aria-disabled / 处在禁用的 fieldset 里都不能填
      enabled: !el.disabled && !el.readOnly && el.getAttribute('aria-disabled') !== 'true'
        && !el.closest('fieldset[disabled]') && !el.closest('[aria-disabled="true"]'),
      viaLabel,
      inputType: String(el.getAttribute('type') || '').toLowerCase(),
    })
  })
  return out
}

function clearMarks(arg: { keys: number[] }) {
  const doc: any = (globalThis as any).document
  for (const key of arg.keys) {
    const el = doc.querySelector(`[data-stp-ff="${key}"]`)
    if (el) el.removeAttribute('data-stp-ff')
  }
}

function readState(arg: { key: number }): any {
  const el: any = (globalThis as any).document.querySelector(`[data-stp-ff="${arg.key}"]`)
  if (!el) return null
  if (el.tagName === 'SELECT') {
    const option = el.selectedOptions && el.selectedOptions[0]
    return {
      value: option ? option.textContent.trim() : '',
      raw: el.value,
      options: Array.from(el.options).map((o: any, index: number) => ({
        index, text: o.textContent.trim(), value: o.value, disabled: o.disabled,
      })),
    }
  }
  if (el.type === 'checkbox' || el.type === 'radio') return { checked: el.checked }
  return { value: el.value }
}

// ── 匹配（纯函数，便于单测） ────────────────────────────────────────

export interface ControlCandidate {
  key: number
  /** 字段名候选（归一化，用于匹配）；radio 为分组名 */
  names: string[]
  /** 与 names 一一对应的页面原文（用于展示给用户确认） */
  labels?: string[]
  /** radio 自己这一项的文字（选项名，归一化） */
  own: string[]
  /** 与 own 一一对应的页面原文 */
  ownLabels?: string[]
  visible: boolean
  enabled: boolean
  /** 原生 input 不可点击、需点外层 label 的组件库复选框 / 单选框 */
  viaLabel?: boolean
  /** input 的 type（小写）；number 类控件填完后页面可能把取值规范化 */
  inputType?: string
}

export interface SelectOption {
  index: number
  text: string
  value: string
  disabled: boolean
}

type Picked = { candidate: ControlCandidate; matchedBy: 'exact' | 'contains' }
type Unpicked = { pending: Pick<FormFillPending, 'field' | 'reason' | 'candidates'> }
const isLive = (c: ControlCandidate) => c.visible && c.enabled
const namesOf = (c: ControlCandidate) => (c.names.length ? c.names : c.own)
const displayOf = (c: ControlCandidate, n: string) => {
  const i = c.names.indexOf(n)
  if (i >= 0) return (c.labels ?? c.names)[i]
  const j = c.own.indexOf(n)
  return j >= 0 ? (c.ownLabels ?? c.own)[j] : n
}
const labelOf = (c: ControlCandidate) => (namesOf(c).length ? displayOf(c, namesOf(c)[0]) : '(未命名控件)')
const ownLabelsOf = (c: ControlCandidate) => c.own.map(n => displayOf(c, n))
const normName = (s: string) => String(s ?? '').replace(/\s+/g, '').replace(/[*＊:：]/g, '').replace(/[（(]\s*必填\s*[)）]/g, '').toLowerCase()

/**
 * 为字段挑出唯一的控件：先按"名字完全一致"找，找不到再按"名字互相包含"找；
 * 匹配到多个时，只有其中恰好一个可见可用才用它，否则视为有歧义。
 */
export function pickCandidate(candidates: ControlCandidate[], field: string): Picked | Unpicked {
  const f = normName(field)
  if (!f) return { pending: { field, reason: 'not_found', candidates: [] } }
  const overlaps = (n: string) => n.includes(f) || (f.includes(n) && n.length >= 2)
  const exact = candidates.filter(c => namesOf(c).some(n => n === f))
  const loose = exact.length ? exact : candidates.filter(c => namesOf(c).some(overlaps))
  const live = loose.filter(isLive)
  if (live.length === 1) return { candidate: live[0], matchedBy: exact.length ? 'exact' : 'contains' }
  if (live.length > 1) return { pending: { field, reason: 'ambiguous', candidates: live.map(labelOf) } }
  if (loose.length > 0) return { pending: { field, reason: 'not_interactive', candidates: loose.map(labelOf) } }
  return { pending: { field, reason: 'not_found', candidates: [] } }
}

/**
 * 单选框：一个字段对应一组同名（同表单项标签）控件，所以要分两级——
 * 先找到唯一的分组名，再在该组的控件里按选项名找到唯一的一个。
 */
export function pickRadio(candidates: ControlCandidate[], field: string, value: string): Picked | Unpicked {
  const f = normName(field)
  const v = normName(value)
  if (!f) return { pending: { field, reason: 'not_found', candidates: [] } }
  const overlaps = (n: string) => n.includes(f) || (f.includes(n) && n.length >= 2)
  // 归一化分组名 → 页面原文
  const groupNames = (list: ControlCandidate[]) => {
    const map = new Map<string, string>()
    for (const c of list) c.names.forEach((n, i) => { if (!map.has(n)) map.set(n, (c.labels ?? c.names)[i]) })
    return map
  }
  const shownOf = (map: Map<string, string>, names: string[]) => names.map(n => map.get(n) ?? n)
  const all = groupNames(candidates)
  const allExact = [...all.keys()].filter(n => n === f)
  const allLoose = allExact.length ? allExact : [...all.keys()].filter(overlaps)
  const liveNames = new Set([...groupNames(candidates.filter(isLive)).keys()])
  const live = allLoose.filter(n => liveNames.has(n))
  if (live.length !== 1) {
    if (live.length > 1) return { pending: { field, reason: 'ambiguous', candidates: shownOf(all, live) } }
    if (allLoose.length > 0) return { pending: { field, reason: 'not_interactive', candidates: shownOf(all, allLoose) } }
    return { pending: { field, reason: 'not_found', candidates: [] } }
  }
  const group = candidates.filter(c => isLive(c) && c.names.includes(live[0]))
  const options = Array.from(new Set(group.flatMap(ownLabelsOf).filter(Boolean)))
  const exact = group.filter(c => c.own.some(n => n === v))
  const loose = exact.length ? exact : group.filter(c => c.own.some(n => n.includes(v) || (v.includes(n) && n.length >= 2)))
  if (loose.length === 1) return { candidate: loose[0], matchedBy: exact.length ? 'exact' : 'contains' }
  if (loose.length > 1) return { pending: { field, reason: 'ambiguous', candidates: Array.from(new Set(loose.flatMap(ownLabelsOf))) } }
  return { pending: { field, reason: 'value_not_found', candidates: options } }
}

/**
 * 原生 select 的选项：先按 value 找唯一项，再按文字完全一致找，找不到再找唯一一个互相包含的；禁用项不算。
 * 文字对上多个可用选项时返回 { ambiguous: true }。
 */
export function pickOption(options: SelectOption[], value: string):
  { index: number; matchedBy: 'exact' | 'contains' } | { ambiguous: true } | null {
  const v = normName(value)
  // 没写要选什么：不匹配任何选项（空串被所有文字"包含"，不能走下面的包含匹配）
  if (!v) return null
  const usable = options.filter(o => !o.disabled && normName(o.text) && normName(o.value))
  const byValue = usable.filter(o => o.value === value)
  if (byValue.length === 1) return { index: byValue[0].index, matchedBy: 'exact' }
  const exact = usable.filter(o => normName(o.text) === v)
  const loose = exact.length ? exact : usable.filter(o => normName(o.text).includes(v) || (v.includes(normName(o.text)) && normName(o.text).length >= 2))
  if (loose.length > 1) return { ambiguous: true }
  return loose.length === 1 ? { index: loose[0].index, matchedBy: exact.length ? 'exact' : 'contains' } : null
}

// ── 执行 ──────────────────────────────────────────────────────────

const ACTION_TIMEOUT_MS = 10000
/** 控件 / 选项可能是异步渲染的：找不到时隔这么久再找一次，最多重试两次 */
const RETRY_DELAY_MS = 1500
const MAX_NOT_FOUND_RETRY = 2

const REASON_TEXT: Record<FormFillPendingReason, string> = {
  not_found: '页面上没有找到对应的控件',
  ambiguous: '匹配到多个控件，无法确定是哪一个',
  not_interactive: '对应的控件不可见或已被禁用',
  value_not_found: '要选的值在选项里不存在',
  action_failed: '操作失败',
}

export function describeFormFillPending(pending: FormFillPending[]): string {
  return pending.map(p => {
    const candidates = p.candidates.length
      ? `（候选：${p.candidates.slice(0, 8).join('、')}${p.candidates.length > 8 ? '…' : ''}）` : ''
    return `- ${actionText(p)}：${REASON_TEXT[p.reason]}${candidates}${p.detail ? ` ${p.detail}` : ''}`
  }).join('\n')
}

/** 有待确认字段时的报错文案：先说明已填好哪些，再逐条列出待确认项 */
export function describeFormFillFailure(result: FormFillResult): string {
  const filled = result.filled.map(f => `${WORD_OF[f.type]}[${f.field}]`).join('、')
  return `formFill 批量填写：已填写 ${result.filled.length} 个字段${filled ? `（${filled}）` : ''}，`
    + `有 ${result.pending.length} 个字段需要确认后才能继续：\n${describeFormFillPending(result.pending)}`
}

const errorMessage = (error: unknown) => String((error as Error)?.message || error).split('\n')[0].slice(0, 200)
const withTimeout = { timeout: ACTION_TIMEOUT_MS }

/**
 * 在当前页面上按动作列表批量填写。字段按顺序执行；能唯一匹配的都填完，
 * 匹配不上或有歧义的记入 pending，最后统一返回（由调用方决定如何处理）。
 * 提供了 visualFallback 时，pending 里的字段逐个改由 Midscene 视觉操作完成。
 */
export async function runFormFill(page: Page, actions: FormFillAction[], options: FormFillOptions = {}): Promise<FormFillResult> {
  const started = Date.now()
  const result: FormFillResult = { filled: [], pending: [], durationMs: 0 }
  const markKeys = new Set<number>()
  let seed = 0
  const kindOf: Record<FormFillType, string> = { input: 'text', select: 'select', check: 'check', uncheck: 'check', radio: 'radio' }

  const bridge: FormFillBridge = options.bridge ?? {
    collect: async (kind, s) => {
      const found = await evaluateInPage(page, collectControls, { kind, seed: s }) as ControlCandidate[]
      for (const c of found) markKeys.add(c.key)
      return found
    },
    read: (key) => evaluateInPage(page, readState, { key }).catch(() => null),
    clear: (keys) => Promise.race([
      evaluateInPage(page, clearMarks, { keys }).catch(() => {}),
      page.waitForTimeout(2000).catch(() => {}),
    ]),
  }
  const collect = async (type: FormFillType): Promise<ControlCandidate[]> => bridge.collect(kindOf[type], ++seed)
  const read = (key: number): Promise<any> => bridge.read(key)
  const retryDelay = () => page.waitForTimeout(RETRY_DELAY_MS).catch(() => {})

  try {
    for (const a of actions) {
      const value = a.value ?? ''
      if (!normName(a.field) || ((a.type === 'input' || a.type === 'select' || a.type === 'radio') && !value)) {
        result.pending.push({ ...a, value, reason: 'value_not_found', candidates: [], detail: '步骤里没有给出字段名或要填的值' })
        continue
      }

      let found: ControlCandidate[]
      try {
        found = await collect(a.type)
        let located = a.type === 'radio' ? pickRadio(found, a.field, value) : pickCandidate(found, a.field)
        for (let retry = 0; retry < MAX_NOT_FOUND_RETRY && 'pending' in located && located.pending.reason === 'not_found'; retry++) {
          await retryDelay()
          found = await collect(a.type)
          located = a.type === 'radio' ? pickRadio(found, a.field, value) : pickCandidate(found, a.field)
        }
        if ('pending' in located) {
          result.pending.push({ ...a, value, ...located.pending })
          continue
        }
        await applyAction(page, a, value, located.candidate, located.matchedBy, result, read, retryDelay)
      } catch (error) {
        // 读不到页面控件（页面跳转、渲染上下文被销毁等）或操作抛错：记为待确认，继续处理后面的字段
        result.pending.push({ ...a, value, reason: 'action_failed', candidates: [], detail: errorMessage(error) })
      }
    }
    // 结构化填写没成的字段：逐个改由 Midscene 视觉操作（自定义下拉框、名字对不上的控件都走这里）
    if (options.visualFallback && result.pending.length > 0) {
      const leftovers: FormFillPending[] = []
      for (const pending of result.pending) {
        let done = false
        try {
          done = await options.visualFallback(pending)
        } catch (error) {
          leftovers.push({ ...pending, reason: 'action_failed', candidates: [], detail: `Midscene 视觉操作失败：${errorMessage(error)}` })
          continue
        }
        if (done) result.filled.push({ type: pending.type, field: pending.field, value: pending.value, matchedBy: 'visual' })
        else leftovers.push({ ...pending, reason: 'action_failed', candidates: [], detail: 'Midscene 视觉操作未能完成该字段' })
      }
      result.pending = leftovers
    }
  } finally {
    // 页面正在跳转时清理可能挂住：最多等 2 秒
    await bridge.clear([...markKeys])
    result.durationMs = Date.now() - started
  }
  return result
}

/** 对已定位到的唯一控件执行动作，并重新读取页面状态确认生效 */
async function applyAction(
  page: Page,
  a: FormFillAction,
  value: string,
  candidate: ControlCandidate,
  matchedBy: 'exact' | 'contains',
  result: FormFillResult,
  read: (key: number) => Promise<any>,
  delay: () => Promise<void>,
): Promise<void> {
  const input = page.locator(`[data-stp-ff="${candidate.key}"]`)
  if (a.type === 'input') {
    await input.fill(value, withTimeout)
    // 触发 blur，让依赖 change / blur 的校验和联动生效
    await input.dispatchEvent('blur', {}, withTimeout).catch(() => {})
  } else if (a.type === 'select') {
    // 选项可能是异步加载的：找不到目标选项时隔一会儿重读一次
    let option: ReturnType<typeof pickOption> = null
    let state: any = null
    for (let retry = 0; retry <= MAX_NOT_FOUND_RETRY; retry++) {
      if (retry > 0) await delay()
      state = await read(candidate.key)
      option = state ? pickOption(state.options, value) : null
      if (option) break
    }
    if (option && 'ambiguous' in option) {
      result.pending.push({ ...a, value, reason: 'ambiguous', candidates: optionTexts(state) })
      return
    }
    if (!option) {
      result.pending.push({ ...a, value, reason: 'value_not_found', candidates: optionTexts(state) })
      return
    }
    await input.selectOption({ index: option.index }, withTimeout)
  } else {
    // 复选框 / 单选框：原生 input 不可点击时点外层 label（先读状态，避免把已是目标状态的又点掉）
    const target = candidate.viaLabel ? input.locator('xpath=ancestor::label[1]') : input
    const state = await read(candidate.key)
    const want = a.type !== 'uncheck'
    if (state && state.checked === want) {
      // 已经是目标状态，不用再点
    } else if (candidate.viaLabel || a.type === 'radio') {
      await target.click(withTimeout)
    } else if (a.type === 'uncheck') {
      await input.uncheck(withTimeout)
    } else {
      await input.check(withTimeout)
    }
  }

  // 重新读取页面状态，确认真的生效；读不到状态一律不算成功
  const state = await read(candidate.key)
  if (!state) {
    result.pending.push({ ...a, value, reason: 'action_failed', candidates: [], detail: '操作后无法读取控件的实际状态' })
    return
  }
  const actual = a.type === 'select' ? state.value : state.checked
  const ok = a.type === 'input' ? inputMatches(candidate, state.value, value)
    : a.type === 'select' ? (normName(actual) === normName(value) || state.raw === value)
    : a.type === 'uncheck' ? actual === false : actual === true
  if (ok) {
    result.filled.push({ type: a.type, field: a.field, value, matchedBy })
  } else {
    const shown = a.type === 'select' ? actual : a.type === 'input' ? state.value : state.checked ? '已勾选' : '未勾选'
    result.pending.push({
      ...a, value, reason: 'action_failed', candidates: [],
      detail: `操作后页面上的实际状态是「${shown ?? ''}」，与期望不符`,
    })
  }
}

const optionTexts = (state: any): string[] =>
  ((state?.options ?? []) as SelectOption[]).map(o => o.text).filter(Boolean)

/** 输入框的实际取值是否符合期望；number 类控件浏览器会把 1e3 / 007 规范化，按数值比较 */
function inputMatches(candidate: ControlCandidate, actual: unknown, expected: string): boolean {
  if (actual === expected) return true
  if (candidate.inputType === 'number' && typeof actual === 'string' && actual !== '') {
    const a = Number(actual)
    const e = Number(expected)
    return Number.isFinite(a) && Number.isFinite(e) && a === e
  }
  return false
}
