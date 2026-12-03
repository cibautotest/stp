/**
 * 录制脚本诊断规则单测
 * 覆盖点：空代码、结构正确、stp 未声明、stp 已声明、括号未闭合、字符串内括号、模板字符串跨行、viewport 提示
 */
import { describe, it, expect } from 'vitest'
import { analyzeScript } from './script-diagnostics'

const byCode = (issues: ReturnType<typeof analyzeScript>, code: string) =>
  issues.filter(i => i.code === code)

describe('analyzeScript', () => {
  it('空代码不产生问题', () => {
    expect(analyzeScript('')).toEqual([])
    expect(analyzeScript('   \n  ')).toEqual([])
  })

  it('结构完整的代码不产生 error', () => {
    const code = [
      "import { chromium } from 'playwright'",
      '',
      'export async function run() {',
      '  const browser = await chromium.launch({ headless: true })',
      '  const page = await browser.newPage({ viewport: { width: 1440, height: 900 } })',
      "  await page.goto('https://example.com')",
      '  await browser.close()',
      '}',
    ].join('\n')
    expect(analyzeScript(code).filter(i => i.severity === 'error')).toEqual([])
  })

  it('使用未声明的 stp 时命中 stp-undeclared 并定位到行', () => {
    const code = [
      'export async function run() {',
      "  await stp.aiAssert('查询结果列表已展示')",
      '}',
    ].join('\n')
    const hits = byCode(analyzeScript(code), 'stp-undeclared')
    expect(hits).toHaveLength(1)
    expect(hits[0].line).toBe(2)
    expect(hits[0].severity).toBe('error')
  })

  it('已声明 stp 时不再提示', () => {
    const code = [
      'declare const stp: { aiAssert: (msg: string) => Promise<void> }',
      'export async function run() {',
      "  await stp.aiAssert('ok')",
      '}',
    ].join('\n')
    expect(byCode(analyzeScript(code), 'stp-undeclared')).toEqual([])
  })

  it('括号未闭合时命中 unmatched-bracket', () => {
    const hits = byCode(analyzeScript('export async function run() {'), 'unmatched-bracket')
    expect(hits).toHaveLength(1)
    expect(hits[0].message).toContain('{ 未闭合')
    expect(hits[0].line).toBe(1)
  })

  it('字符串内的括号不误报', () => {
    const code = [
      "const s = '(a) [b] {c}'",
      "const t = \"(\"",
    ].join('\n')
    expect(byCode(analyzeScript(code), 'unmatched-bracket')).toEqual([])
  })

  it('跨行模板字符串不误报未闭合', () => {
    const code = [
      'const msg = `第一行',
      '第二行 (未配对',
      '结束`',
    ].join('\n')
    expect(byCode(analyzeScript(code), 'unclosed-template')).toEqual([])
    expect(byCode(analyzeScript(code), 'unmatched-bracket')).toEqual([])
  })

  it('newPage 未指定 viewport 时给出提示级问题', () => {
    const code = 'const page = await browser.newPage()'
    const hits = byCode(analyzeScript(code), 'viewport-default')
    expect(hits).toHaveLength(1)
    expect(hits[0].severity).toBe('warning')
  })

  it('问题按行列升序排列', () => {
    const code = [
      'export async function run() {',
      "  await stp.aiTap('查询')",
      "  const s = 'abc",
    ].join('\n')
    const issues = analyzeScript(code)
    const lines = issues.map(i => i.line)
    expect([...lines].sort((a, b) => a - b)).toEqual(lines)
  })
})
