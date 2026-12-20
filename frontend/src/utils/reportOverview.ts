import type { CaseExecutionConfig } from '@/types'
import { normalizeCaseExecutionConfig } from './caseExecutionConfig'

/** 报告概览（用例报告 / 计划报告共用）的高密度键值区数据模型 */
export interface OverviewItem {
  label: string
  value?: string | number | null
  /** text 默认；tag 渲染为 Element Plus 标签；list 渲染为并排 chip */
  type?: 'text' | 'tag' | 'list'
  tagType?: 'success' | 'warning' | 'danger' | 'info' | 'primary'
  entries?: string[]
  /** 跨整行（长文本 / 参数列表） */
  wide?: boolean
  mono?: boolean
  tone?: 'success' | 'danger' | 'warning' | 'muted'
}

export interface OverviewSection {
  title: string
  /** 标题右侧补充说明（如配置来源提示） */
  note?: string
  /** 无条目时的占位文案 */
  emptyText?: string
  columns?: 1 | 2 | 3
  items: OverviewItem[]
}

export interface ExecutionConfigLoginMethod {
  id: string
  name?: string
  type?: string
  username?: string
}

export interface ReportExecutionConfigView extends Omit<CaseExecutionConfig, 'dispatchMode'> {
  dispatchMode: CaseExecutionConfig['dispatchMode'] | null
}

export function reportTypeLabel(type?: string | null): string {
  if (type === 'BATCH') return '批量合并报告'
  if (type === 'LEGACY_BATCH') return '历史批量报告'
  if (type === 'SINGLE') return '用例报告'
  return type || '用例报告'
}

/** 解析报告上的执行配置快照 JSON；空白/非法/非对象返回 null */
export function parseReportExecutionConfig(raw?: string | null): ReportExecutionConfigView | null {
  if (!raw || !raw.trim()) return null
  let parsed: unknown
  try {
    parsed = JSON.parse(raw)
  } catch {
    return null
  }
  if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) return null
  const source = parsed as Record<string, unknown>
  const config = normalizeCaseExecutionConfig(parsed, false)
  return {
    ...config,
    // 快照里显式写 null 表示"按用户/项目默认规则"，不能按默认平台节点误显示
    dispatchMode: source.dispatchMode === null ? null : config.dispatchMode,
    executionConcurrency: source.executionConcurrency === 'PARALLEL' ? 'PARALLEL'
      : source.executionConcurrency === 'SERIAL' ? 'SERIAL' : undefined,
  }
}

export function executionModeLabel(mode?: string | null): string {
  if (mode === 'YAML') return 'YAML 脚本'
  if (mode === 'CODE') return '录制脚本（CODE）'
  if (mode === 'NLP') return '自然语言（NLP）'
  return mode || '-'
}

export function dispatchModeLabel(mode?: string | null): string {
  if (mode === 'LOCAL') return '本地执行机'
  if (mode === 'PLATFORM') return '平台节点'
  return '默认（按用户/项目设置）'
}

export function loginAccountLabel(loginMethodId: string | null | undefined, loginMethods: ExecutionConfigLoginMethod[]): string {
  if (!loginMethodId) return '不登录'
  const method = loginMethods.find(item => item.id === loginMethodId)
  if (!method) return `账户 ${loginMethodId}`
  const typeLabel = method.type === 'cas' ? 'CAS' : method.type === 'local' ? '本地' : '免登录'
  return `${typeLabel} · ${method.username || method.name || method.id}`
}

/** 把执行配置快照转换为报告概览的键值条目 */
export function buildExecutionConfigItems(
  raw: string | null | undefined,
  loginMethods: ExecutionConfigLoginMethod[],
  options: { includeConcurrency?: boolean } = {},
): OverviewItem[] {
  const config = parseReportExecutionConfig(raw)
  if (!config) return []
  const items: OverviewItem[] = [
    { label: '执行方式', value: dispatchModeLabel(config.dispatchMode) },
    { label: '执行模式', value: executionModeLabel(config.executionMode) },
    { label: '登录账户', value: loginAccountLabel(config.loginMethodId, loginMethods) },
    { label: '浏览器', value: config.headless ? '无头' : '有头' },
    { label: '深度定位', value: config.deepLocate === false ? '关闭' : '开启' },
    { label: '重规划次数', value: config.replanningCycleLimit ? `${config.replanningCycleLimit} 次` : '默认' },
  ]
  if (options.includeConcurrency) {
    items.push({
      label: '执行顺序',
      value: config.executionConcurrency === 'PARALLEL' ? '并行' : '串行',
    })
  }
  const entries = Object.entries(config.params || {}).map(([key, value]) => `${key}=${value}`)
  if (entries.length) {
    items.push({ label: '参数覆盖', type: 'list', entries, wide: true })
  } else {
    items.push({ label: '参数覆盖', value: '无', wide: true })
  }
  return items
}
