/**
 * Playwright 录制脚本的轻量静态诊断（纯函数，供 CodeMirror linter 与单测复用）
 *
 * 覆盖两类问题：
 * 1. 结构性错误：括号不匹配、字符串/模板字符串未闭合；
 * 2. 运行时符号：录制脚本中的 `stp.*` 由执行机注入，本地缺声明时给出提示。
 *
 * 说明：不做真实 TypeScript 类型检查（需语言服务与 worker，成本不匹配），
 * 规则保持“宁可少报、不可误报”。
 */

export type ScriptIssueSeverity = 'error' | 'warning'

export interface ScriptIssue {
  /** 1 起始行号 */
  line: number
  /** 1 起始列号 */
  column: number
  /** 结束列号（同一行内，用于波浪线范围） */
  endColumn: number
  severity: ScriptIssueSeverity
  message: string
  /** 规则标识：unclosed-string / unclosed-template / unmatched-bracket / stp-undeclared / viewport-default */
  code: string
}

interface OpenBracket {
  char: string
  line: number
  column: number
}

const CLOSER_TO_OPENER: Record<string, string> = { ')': '(', ']': '[', '}': '{' }

/** stp 的任一合法声明形态（声明后即不再提示） */
const STP_DECL_RE = /\b(?:const|let|var|function)\s+stp\b|\bdeclare\s+(?:const|let|var)\s+stp\b|\bstp\s*:\s*[A-Za-z_$]/

/** 跳过普通字符串（' / "），返回结束引号下标；未闭合返回 -1 */
function skipQuoted(text: string, start: number, quote: string): number {
  for (let i = start + 1; i < text.length; i++) {
    if (text[i] === '\\') { i++; continue }
    if (text[i] === quote) return i
  }
  return -1
}

/** 扫描括号配对与字符串闭合 */
function scanStructure(code: string, issues: ScriptIssue[]): void {
  const lines = code.split('\n')
  const stack: OpenBracket[] = []
  let inBlockComment = false
  let templateStart: { line: number; column: number } | null = null

  // 用显式 for 循环而非 forEach：跨行状态（模板字符串/块注释）需要在同一作用域内赋值，
  // 否则 TS 的控制流分析会把状态收窄成 null，导致后续判空分支被推断为 never。
  for (let index = 0; index < lines.length; index++) {
    const text = lines[index]
    const line = index + 1
    let i = 0

    while (i < text.length) {
      const ch = text[i]
      const next = text[i + 1]

      if (inBlockComment) {
        if (ch === '*' && next === '/') { inBlockComment = false; i += 2; continue }
        i++
        continue
      }

      // 模板字符串内部不做括号判定（避免 `${}` 与文案括号误报）
      if (templateStart) {
        if (ch === '\\') { i += 2; continue }
        if (ch === '`') templateStart = null
        i++
        continue
      }

      if (ch === '/' && next === '/') break
      if (ch === '/' && next === '*') { inBlockComment = true; i += 2; continue }

      if (ch === "'" || ch === '"') {
        const end = skipQuoted(text, i, ch)
        if (end < 0) {
          issues.push({
            line, column: i + 1, endColumn: text.length + 1,
            severity: 'error', code: 'unclosed-string', message: `字符串未闭合（${ch}）`,
          })
          break
        }
        i = end + 1
        continue
      }

      if (ch === '`') {
        templateStart = { line, column: i + 1 }
        i++
        continue
      }

      if (ch === '(' || ch === '[' || ch === '{') {
        stack.push({ char: ch, line, column: i + 1 })
      } else if (ch === ')' || ch === ']' || ch === '}') {
        const top = stack.pop()
        if (!top || top.char !== CLOSER_TO_OPENER[ch]) {
          issues.push({
            line, column: i + 1, endColumn: i + 2,
            severity: 'error', code: 'unmatched-bracket', message: `多余的 ${ch}，没有匹配的 ${CLOSER_TO_OPENER[ch]}`,
          })
        }
      }
      i++
    }
  }

  if (templateStart) {
    issues.push({
      line: templateStart.line, column: templateStart.column, endColumn: templateStart.column + 1,
      severity: 'error', code: 'unclosed-template', message: '模板字符串未闭合（`）',
    })
  }
  // 剩余未闭合的左括号逐条上报
  stack.forEach(open => {
    issues.push({
      line: open.line, column: open.column, endColumn: open.column + 1,
      severity: 'error', code: 'unmatched-bracket', message: `${open.char} 未闭合`,
    })
  })
}

/** 运行时注入符号与常见提示 */
function scanRuntimeSymbols(code: string, issues: ScriptIssue[]): void {
  if (!STP_DECL_RE.test(code)) {
    code.split('\n').forEach((text, index) => {
      if (text.trimStart().startsWith('//')) return
      const match = /\bstp\s*\./.exec(text)
      if (!match) return
      issues.push({
        line: index + 1,
        column: match.index + 1,
        endColumn: match.index + 4,
        severity: 'error',
        code: 'stp-undeclared',
        message: "找不到名称 'stp'。stp 由执行机在运行时注入，本地无类型声明，保存后在执行机可正常调用",
      })
    })
  }

  if (/newPage\s*\(\s*\)/.test(code) && !/viewport/.test(code)) {
    const index = code.split('\n').findIndex(l => /newPage\s*\(\s*\)/.test(l))
    if (index >= 0) {
      issues.push({
        line: index + 1,
        column: 1,
        endColumn: 2,
        severity: 'warning',
        code: 'viewport-default',
        message: 'newPage() 未指定 viewport，将使用执行机默认视口',
      })
    }
  }
}

/** 分析脚本，返回按行列排序的问题列表 */
export function analyzeScript(code: string): ScriptIssue[] {
  const issues: ScriptIssue[] = []
  if (!code || !code.trim()) return issues

  scanStructure(code, issues)
  scanRuntimeSymbols(code, issues)

  return issues.sort((a, b) => a.line - b.line || a.column - b.column)
}
