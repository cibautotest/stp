/**
 * 统一步骤编排核心逻辑（唯一真相源 steps）。
 * 类型注册表 / 派生 NLP / 缓存默认 / 变量扫描，与后端 util/Steps.java、引擎 steps-dispatch.ts 保持一致。
 * 首期支持平铺类型化步骤；group/ref 嵌套与资产引用为后续阶段。
 */

export interface StepItem {
  id: string
  type: string
  name?: string
  params: Record<string, any>
  description?: string
  cacheable?: boolean
  output?: string
  /** group 步的子步骤（本地嵌套） */
  steps?: StepItem[]
  /** 展开来源标注（后端展开器产出：{group} 或 {asset,version}） */
  source?: Record<string, any>
}

export interface StepField {
  k: string
  l: string
  kind: 'input' | 'textarea' | 'select' | 'code'
  ph?: string
  wide?: boolean
  narrow?: boolean
  mono?: boolean
  opts?: [string, string][]
}

export interface StepTypeDef {
  label: string
  cn: string
  group: string
  color: string
  op: string
  fields: StepField[]
  nlp: (s: StepItem) => string
}

export const STEP_GROUPS = [
  { id: 'free', label: '自由意图（默认推荐）' },
  { id: 'nav', label: '导航' },
  { id: 'interact', label: '交互' },
  { id: 'verify', label: '断言与等待' },
  { id: 'extract', label: '数据提取' },
  { id: 'file', label: '文件' },
  { id: 'advanced', label: '高级' },
  { id: 'compose', label: '步骤组合' },
  { id: 'asset', label: '资产引用' },
]

const p = (s: StepItem, k: string): string => String(s.params?.[k] ?? '')
const outVar = (s: StepItem): string => p(s, 'output') || 'runtime.?'

export const STEP_TYPES: Record<string, StepTypeDef> = {
  act: { label: 'act', cn: '自然语言', group: 'free', color: 'primary', op: 'aiAct',
    fields: [{ k: 'text', l: '业务意图（一句话，AI 自动规划执行）', kind: 'textarea', ph: '例：在首页选择付款账户，进入单笔转账页面', wide: true }],
    nlp: (s) => p(s, 'text') },
  gotoUrl: { label: 'gotoUrl', cn: '打开页面', group: 'nav', color: 'info', op: 'gotoUrl',
    fields: [{ k: 'url', l: 'URL（可含变量）', kind: 'input', ph: 'https://… 或 ${env.bankUrl}', wide: true }],
    nlp: (s) => `打开 ${p(s, 'url')}` },
  reload: { label: 'reload', cn: '刷新页面', group: 'nav', color: 'info', op: 'reload', fields: [], nlp: () => '刷新当前页面' },
  goBack: { label: 'goBack', cn: '后退', group: 'nav', color: 'info', op: 'goBack', fields: [], nlp: () => '浏览器后退一页' },
  goForward: { label: 'goForward', cn: '前进', group: 'nav', color: 'info', op: 'goForward', fields: [], nlp: () => '浏览器前进一页' },
  tap: { label: 'tap', cn: '点击', group: 'interact', color: 'cyan', op: 'aiTap',
    fields: [{ k: 'locate', l: '目标描述（自然语言定位）', kind: 'input', ph: '例：提交按钮', wide: true }],
    nlp: (s) => `点击${p(s, 'locate')}` },
  input: { label: 'input', cn: '输入', group: 'interact', color: 'cyan', op: 'aiInput',
    fields: [{ k: 'locate', l: '目标输入框', kind: 'input', ph: '例：收款人账号输入框', wide: true },
      { k: 'value', l: '输入值（可含变量）', kind: 'input', ph: '${case.payeeAccount}', wide: true },
      { k: 'mode', l: '模式', kind: 'select', opts: [['replace', '清空后输入'], ['append', '追加输入']], narrow: true }],
    nlp: (s) => `在${p(s, 'locate')}${p(s, 'mode') === 'append' ? '追加输入' : '输入'} ${p(s, 'value')}` },
  hover: { label: 'hover', cn: '悬停', group: 'interact', color: 'cyan', op: 'aiHover',
    fields: [{ k: 'locate', l: '目标描述', kind: 'input', wide: true }], nlp: (s) => `悬停在${p(s, 'locate')}` },
  rightClick: { label: 'rightClick', cn: '右键', group: 'interact', color: 'cyan', op: 'aiRightClick',
    fields: [{ k: 'locate', l: '目标描述', kind: 'input', wide: true }], nlp: (s) => `右键点击${p(s, 'locate')}` },
  doubleClick: { label: 'doubleClick', cn: '双击', group: 'interact', color: 'cyan', op: 'aiDoubleClick',
    fields: [{ k: 'locate', l: '目标描述', kind: 'input', wide: true }], nlp: (s) => `双击${p(s, 'locate')}` },
  clearInput: { label: 'clearInput', cn: '清空输入', group: 'interact', color: 'cyan', op: 'aiClearInput',
    fields: [{ k: 'locate', l: '目标输入框', kind: 'input', wide: true }], nlp: (s) => `清空${p(s, 'locate')}` },
  scroll: { label: 'scroll', cn: '滚动', group: 'interact', color: 'cyan', op: 'aiScroll',
    fields: [{ k: 'direction', l: '方向', kind: 'select', opts: [['down', '向下'], ['up', '向上'], ['left', '向左'], ['right', '向右']], narrow: true },
      { k: 'distance', l: '距离(px)', kind: 'input', ph: '500', narrow: true },
      { k: 'locate', l: '滚动区域（可选，默认整页）', kind: 'input', wide: true }],
    nlp: (s) => `在${p(s, 'locate') || '页面'}向${({ down: '下', up: '上', left: '左', right: '右' } as Record<string, string>)[p(s, 'direction') || 'down']}滚动 ${p(s, 'distance') || 500}px` },
  keyboardPress: { label: 'keyboardPress', cn: '按键', group: 'interact', color: 'cyan', op: 'aiKeyboardPress',
    fields: [{ k: 'key', l: '键名', kind: 'input', ph: 'Enter / Tab / Escape', narrow: true },
      { k: 'locate', l: '焦点元素（可选）', kind: 'input', wide: true }],
    nlp: (s) => `按下 ${p(s, 'key')} 键` },
  select: { label: 'select', cn: '下拉选择', group: 'interact', color: 'cyan', op: 'aiAct',
    fields: [{ k: 'locate', l: '下拉框描述', kind: 'input', ph: '例：付款账户下拉框', wide: true },
      { k: 'option', l: '要选择的选项（可含变量）', kind: 'input', ph: '例：6222****8891', wide: true }],
    nlp: (s) => `在${p(s, 'locate')}下拉中选择「${p(s, 'option')}」` },
  datePicker: { label: 'datePicker', cn: '日期选择', group: 'interact', color: 'cyan', op: 'aiAct',
    fields: [{ k: 'locate', l: '日期控件描述', kind: 'input', ph: '例：转账日期选择框', wide: true },
      { k: 'date', l: '日期值（可含变量 · 动态默认不缓存）', kind: 'input', ph: '例：2026-12-29', wide: true }],
    nlp: (s) => `在${p(s, 'locate')}选择日期 ${p(s, 'date')}` },
  check: { label: 'check', cn: '勾选/开关', group: 'interact', color: 'cyan', op: 'aiAct',
    fields: [{ k: 'locate', l: '复选框/单选/开关描述', kind: 'input', ph: '例：「同意协议」复选框', wide: true },
      { k: 'state', l: '动作', kind: 'select', opts: [['check', '勾选'], ['uncheck', '取消勾选'], ['toggle', '切换']], narrow: true }],
    nlp: (s) => `${({ check: '勾选', uncheck: '取消勾选', toggle: '切换' } as Record<string, string>)[p(s, 'state') || 'check']}${p(s, 'locate')}` },
  assert: { label: 'assert', cn: '断言', group: 'verify', color: 'success', op: 'aiAssert',
    fields: [{ k: 'assertion', l: '断言描述（自然语言）', kind: 'textarea', ph: '例：页面显示交易流水号，状态为待审批', wide: true }],
    nlp: (s) => `断言：${p(s, 'assertion')}` },
  waitFor: { label: 'waitFor', cn: '等待条件', group: 'verify', color: 'warning', op: 'aiWaitFor',
    fields: [{ k: 'condition', l: '等待条件（自然语言）', kind: 'input', ph: '例：审批确认页面加载完成', wide: true },
      { k: 'timeout', l: '超时(ms)', kind: 'input', ph: '15000', narrow: true }],
    nlp: (s) => `等待「${p(s, 'condition')}」（超时 ${p(s, 'timeout') || 15000}ms）` },
  sleep: { label: 'sleep', cn: '固定等待', group: 'verify', color: 'warning', op: 'sleep',
    fields: [{ k: 'ms', l: '等待时长(ms)', kind: 'input', ph: '2000', narrow: true }],
    nlp: (s) => `固定等待 ${p(s, 'ms') || 0}ms` },
  query: { label: 'query', cn: '提取数据', group: 'extract', color: 'violet', op: 'aiQuery',
    fields: [{ k: 'demand', l: '提取描述（期望的数据结构）', kind: 'textarea', ph: '例：提取页面显示的交易流水号', wide: true },
      { k: 'output', l: '输出到运行时变量', kind: 'input', ph: 'runtime.txnId', mono: true }],
    nlp: (s) => `提取：${p(s, 'demand')} → \${${outVar(s)}}` },
  boolean: { label: 'boolean', cn: '提取布尔', group: 'extract', color: 'violet', op: 'aiBoolean',
    fields: [{ k: 'prompt', l: '判断问题', kind: 'input', wide: true }, { k: 'output', l: '输出变量', kind: 'input', mono: true }],
    nlp: (s) => `判断：${p(s, 'prompt')} → \${${outVar(s)}}` },
  number: { label: 'number', cn: '提取数字', group: 'extract', color: 'violet', op: 'aiNumber',
    fields: [{ k: 'prompt', l: '提取描述', kind: 'input', wide: true }, { k: 'output', l: '输出变量', kind: 'input', mono: true }],
    nlp: (s) => `提取数字：${p(s, 'prompt')} → \${${outVar(s)}}` },
  string: { label: 'string', cn: '提取文本', group: 'extract', color: 'violet', op: 'aiString',
    fields: [{ k: 'prompt', l: '提取描述', kind: 'input', wide: true }, { k: 'output', l: '输出变量', kind: 'input', mono: true }],
    nlp: (s) => `提取文本：${p(s, 'prompt')} → \${${outVar(s)}}` },
  ask: { label: 'ask', cn: '问答提取', group: 'extract', color: 'violet', op: 'aiAsk',
    fields: [{ k: 'question', l: '问题（自然语言）', kind: 'textarea', wide: true }, { k: 'output', l: '输出变量', kind: 'input', mono: true }],
    nlp: (s) => `问答：${p(s, 'question')} → \${${outVar(s)}}` },
  uploadFile: { label: 'uploadFile', cn: '上传文件', group: 'file', color: 'orange', op: 'uploadFile',
    fields: [{ k: 'filePath', l: '文件路径', kind: 'input', wide: true }, { k: 'target', l: '上传控件描述', kind: 'input' }],
    nlp: (s) => `上传文件 ${p(s, 'filePath')} 到${p(s, 'target') || '上传控件'}` },
  downloadFile: { label: 'downloadFile', cn: '下载文件', group: 'file', color: 'orange', op: 'downloadFile',
    fields: [{ k: 'target', l: '下载按钮描述', kind: 'input', wide: true }, { k: 'savePath', l: '保存路径（可选）', kind: 'input' }],
    nlp: (s) => `下载文件：点击${p(s, 'target')}` },
  assertFile: { label: 'assertFile', cn: '文件断言', group: 'file', color: 'orange', op: 'assertFile',
    fields: [{ k: 'fileName', l: '文件名', kind: 'input' }, { k: 'expectation', l: '内容预期（自然语言）', kind: 'input', wide: true }],
    nlp: (s) => `断言文件 ${p(s, 'fileName')} 内容满足：${p(s, 'expectation')}` },
  javascript: { label: 'javascript', cn: '执行 JS', group: 'advanced', color: 'info', op: 'javascript',
    fields: [{ k: 'code', l: 'JavaScript（页面上下文执行）', kind: 'code', ph: 'return document.title;', wide: true }],
    nlp: () => '执行 JS 脚本' },
  recordToReport: { label: 'recordToReport', cn: '记录截图', group: 'advanced', color: 'info', op: 'recordToReport',
    fields: [{ k: 'title', l: '记录标题', kind: 'input', ph: '例：转账完成凭证', wide: true }],
    nlp: (s) => `记录截图：${p(s, 'title')}` },
  locate: { label: 'locate', cn: '定位元素', group: 'advanced', color: 'info', op: 'aiLocate',
    fields: [{ k: 'locate', l: '目标描述', kind: 'input', wide: true }, { k: 'output', l: '输出位置变量（可选）', kind: 'input', mono: true }],
    nlp: (s) => `定位元素：${p(s, 'locate')}${p(s, 'output') ? ` → \${${p(s, 'output')}}` : ''}` },
  group: { label: 'group', cn: '步骤组', group: 'compose', color: 'violet', op: '(展开)',
    fields: [], nlp: (s) => `步骤组「${s.name || '未命名'}」（${(s.steps || []).length} 步）` },
  ref: { label: 'ref', cn: '引用步骤组', group: 'asset', color: 'primary', op: '(展开)',
    fields: [], nlp: (s) => `引用步骤组「${p(s, 'assetName') || p(s, 'assetId') || '?'}」` },
}

const EXTRACT_TYPES = ['query', 'boolean', 'number', 'string', 'ask', 'locate']
export const isExtractType = (t: string): boolean => EXTRACT_TYPES.includes(t)
export const defaultCacheable = (t: string): boolean => !(isExtractType(t) || t === 'datePicker')

export const typeDef = (t: string): StepTypeDef => STEP_TYPES[t] || STEP_TYPES.act
export const descOf = (s: StepItem): string => {
  try { return typeDef(s.type).nlp(s) } catch { return '' }
}

let seq = 0
export const stepId = (): string => `s${Date.now().toString(36)}${(seq++).toString(36)}${Math.random().toString(36).slice(2, 6)}`

export function newStep(type = 'act'): StepItem {
  const def = typeDef(type)
  const params: Record<string, any> = {}
  def.fields.forEach((f) => { params[f.k] = f.kind === 'select' ? (f.opts?.[0]?.[0] ?? '') : '' })
  if (type === 'waitFor') params.timeout = '15000'
  if (type === 'sleep') params.ms = '2000'
  if (type === 'scroll') { params.direction = 'down'; params.distance = '500' }
  if (type === 'input') params.mode = 'replace'
  if (type === 'ref') params.bindings = {}
  const step: StepItem = { id: stepId(), type, name: '', params, cacheable: defaultCacheable(type) }
  if (type === 'group') step.steps = []
  return step
}

/** 步骤列表 → 派生 NLP（每步一行，过滤空行） */
export function stepsToNlp(steps: StepItem[]): string {
  return steps.map(descOf).map((l) => l.trim()).filter(Boolean).join('\n')
}

/** 整段 NLP → 步骤列表（每非空行一个 act 步，存量兼容/快捷录入） */
export function nlpToSteps(nlp: string): StepItem[] {
  return (nlp || '').split(/\r?\n/).map((l) => l.trim()).filter(Boolean)
    .map((line) => ({ id: stepId(), type: 'act', name: line, params: { text: line }, cacheable: true }))
}

export function parseSteps(json?: string | null): StepItem[] {
  if (!json || !json.trim()) return []
  try {
    const arr = JSON.parse(json)
    return Array.isArray(arr) ? arr : []
  } catch { return [] }
}

export const serializeSteps = (steps: StepItem[]): string => JSON.stringify(steps)

/** 扫描步骤 params 中的 ${路径} 引用（递归，去重保持顺序） */
export function scanStepVars(steps: StepItem[]): string[] {
  const set = new Set<string>()
  const walk = (node: any) => {
    if (typeof node === 'string') {
      (node.match(/\$\{([^}]+)\}/g) || []).forEach((m) => set.add(m.slice(2, -1)))
    } else if (Array.isArray(node)) node.forEach(walk)
    else if (node && typeof node === 'object') Object.values(node).forEach(walk)
  }
  steps.forEach((s) => walk(s.params))
  return [...set]
}