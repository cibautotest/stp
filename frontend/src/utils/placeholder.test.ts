import { describe, it, expect, beforeEach } from 'vitest'
import {
  scanPlaceholders,
  placeholderNames,
  placeholderQueryAt,
  suggestPaths,
  completePlaceholder,
  replacePathAt,
  insertTextFor,
  placeholderStatusOf,
  placeholderReasonOf,
  resolvePreview,
  stripLineComments,
  replaceLiteralWithPlaceholder,
  resolvePreviewText,
  isTestUrlAcceptable,
  buildParamOverrides,
  environmentTree,
  setActiveVariables,
  searchVariableCandidates,
  namespacedTree,
  type PathCandidate,
} from './placeholder'
import type { JsonObject } from './variableTree'
import type { PlaceholderResolution } from '@/types'

/**
 * 占位符工具单测。样例与后端 PlaceholderScannerTest / ParameterServiceTest 及执行引擎
 * execute-service/test/placeholder.test.ts 逐条对应，任一侧新增用例必须同步其它两侧。
 */
const tree = (): JsonObject => ({
  baseUrl: 'http://uat',
  贷款: [{ 贷款编号: '1212', 主贷人: { 姓名: '444' } }],
})

const resolution = (values: Record<string, string>, unresolved: string[] = []): PlaceholderResolution => ({
  values,
  sources: Object.fromEntries(Object.keys(values).map((k) => [k, 'env'])) as never,
  unresolved,
  levels: {},
  environmentName: 'UAT',
})

describe('占位符扫描', () => {
  it('识别 ${路径}，含数组下标与中文 key', () => {
    expect(placeholderNames('输入 ${贷款[0].主贷人.姓名} 和 ${baseUrl}'))
      .toEqual(['贷款[0].主贷人.姓名', 'baseUrl'])
  })

  it('$${路径} 转义不计入', () => {
    expect(placeholderNames('输入 $${贷款[0].贷款编号}')).toEqual([])
  })

  it('空内容 / 未闭合不识别；内容超 500 字符不识别', () => {
    expect(placeholderNames('${} $ ${')).toEqual([])
    expect(placeholderNames('${' + 'a'.repeat(500) + '}')).toHaveLength(1)
    expect(placeholderNames('${' + 'a'.repeat(501) + '}')).toEqual([])
  })

  it('token 切分保留原文顺序与位置', () => {
    const tokens = scanPlaceholders('A $${x} B ${y} C')
    expect(tokens.map((t) => t.type)).toEqual(['text', 'escape', 'text', 'placeholder', 'text'])
    expect(tokens.map((t) => t.text).join('')).toBe('A $${x} B ${y} C')
  })

  it('语法非法的路径仍被扫描（交给状态判定报原因）', () => {
    expect(placeholderNames('${贷款[01].贷款编号}')).toEqual(['贷款[01].贷款编号'])
  })
})

describe('状态判定', () => {
  beforeEach(() => setActiveVariables(tree()))

  it('有值 → ok；取不到 → unresolved；语法非法 / 非叶子 → invalid', () => {
    const res = resolution({ '贷款[0].贷款编号': '1212' })
    expect(placeholderStatusOf('贷款[0].贷款编号', res)).toBe('ok')
    expect(placeholderStatusOf('贷款[0].主贷人', res)).toBe('invalid')
    expect(placeholderStatusOf('贷款[01]', res)).toBe('invalid')
    expect(placeholderStatusOf('nope.deep', res)).toBe('unresolved')
  })

  it('原因文案区分越界 / 非叶子 / 不存在', () => {
    const res = resolution({})
    expect(placeholderReasonOf('贷款[3].贷款编号', res)).toContain('越界')
    expect(placeholderReasonOf('贷款[0].主贷人', res)).toContain('不是叶子节点')
    expect(placeholderReasonOf('nope', res)).toContain('不存在')
  })

  it('没有环境树时回落到通用原因', () => {
    setActiveVariables(null)
    expect(placeholderReasonOf('a.b', resolution({}))).toContain('没有该路径')
  })
})

describe('路径补全', () => {
  const ctxOf = (text: string) => placeholderQueryAt(text)

  it('上下文解析：顶层 / 对象续接 / 数组下标', () => {
    expect(ctxOf('输入 ${')).toMatchObject({ prefix: '', segment: '', mode: 'key' })
    expect(ctxOf('${贷')).toMatchObject({ prefix: '', segment: '贷', mode: 'key' })
    expect(ctxOf('${贷款[')).toMatchObject({ prefix: '贷款', segment: '', mode: 'index' })
    expect(ctxOf('${贷款[1')).toMatchObject({ prefix: '贷款', segment: '1', mode: 'index' })
    expect(ctxOf('${贷款[0].主')).toMatchObject({ prefix: '贷款[0]', segment: '主', mode: 'key' })
  })

  it('已闭合 / 换行 / 转义不触发', () => {
    expect(ctxOf('$')).toBeNull()
    expect(ctxOf('$ {a}')).toBeNull()
    expect(ctxOf('$${a')).toBeNull()
  })

  it('候选：顶层字段、对象字段、数组下标', () => {
    const top = suggestPaths(tree(), ctxOf('${'))
    expect(top.map((c) => c.label).sort()).toEqual(['baseUrl', '贷款'].sort())
    expect(top.find((c) => c.label === '贷款')?.kind).toBe('array')

    const inner = suggestPaths(tree(), ctxOf('${贷款[0].'))
    expect(inner.map((c) => c.label)).toEqual(['主贷人', '贷款编号'].sort((a, b) => a.localeCompare(b)))

    const idx = suggestPaths(tree(), ctxOf('${贷款['))
    expect(idx.map((c) => c.label)).toEqual(['[0]'])
    expect(idx[0].kind).toBe('object')
  })

  it('前缀过滤，无匹配返回空', () => {
    expect(suggestPaths(tree(), ctxOf('${贷')).map((c) => c.label)).toEqual(['贷款'])
    expect(suggestPaths(tree(), ctxOf('${zzz'))).toEqual([])
  })

  it('选中对象续 "."、数组续 "["、叶子闭合 "}"', () => {
    const obj: PathCandidate = { label: '主贷人', kind: 'object', path: '贷款[0].主贷人' }
    const arr: PathCandidate = { label: '贷款', kind: 'array', path: '贷款' }
    const leaf: PathCandidate = { label: '贷款编号', kind: 'leaf', path: '贷款[0].贷款编号', value: '1212' }
    expect(insertTextFor(obj, { prefix: '贷款[0]', segment: '', from: 0, mode: 'key' })).toBe('主贷人.')
    expect(insertTextFor(arr, { prefix: '', segment: '', from: 0, mode: 'key' })).toBe('贷款[')
    expect(insertTextFor(leaf, { prefix: '贷款[0]', segment: '', from: 0, mode: 'key' })).toBe('贷款编号}')
    expect(insertTextFor({ label: '[0]', kind: 'object', path: '贷款[0]' }, { prefix: '贷款', segment: '', from: 0, mode: 'index' })).toBe('0].')
  })

  it('replacePathAt：从 ${ 之后整段替换成完整路径（全景选择器用）', () => {
    const value = '输入 ${贷款[0].贷} 与其它'
    const caret = '输入 ${贷款[0].贷'.length
    const out = replacePathAt(value, caret, '贷款[0].贷款编号')
    expect(out?.value).toBe('输入 ${贷款[0].贷款编号} 与其它')
    expect(out?.caret).toBe('输入 ${贷款[0].贷款编号}'.length)

    // 没有右括号时自动补
    const open = replacePathAt('输入 ${', 5, 'baseUrl')
    expect(open?.value).toBe('输入 ${baseUrl}')

    // 不在占位符内返回 null
    expect(replacePathAt('无占位符', 4, 'a')).toBeNull()
  })

  it('completePlaceholder 替换当前片段并定位光标；已有 } 不重复补', () => {
    const leaf: PathCandidate = { label: '贷款编号', kind: 'leaf', path: '贷款[0].贷款编号', value: '1212' }
    const done = completePlaceholder('输入 ${贷款[0].贷}', '输入 ${贷款[0].贷'.length, leaf)
    expect(done?.value).toBe('输入 ${贷款[0].贷款编号}')
    expect(done?.caret).toBe('输入 ${贷款[0].贷款编号}'.length)

    const withClose = completePlaceholder('输入 ${贷款[0].贷}', '输入 ${贷款[0].贷'.length, leaf)
    expect(withClose).not.toBeNull()

    expect(completePlaceholder('无占位符', 4, leaf)).toBeNull()
  })
})

describe('变量名模糊搜索（首弹搜索框）', () => {
  it('全部叶子按路径 / 值不区分大小写匹配，路径命中排在仅值命中之前', () => {
    const root = {
      baseUrl: 'http://uat',
      贷款: [{ 贷款编号: '1212', 主贷人: { 姓名: '张四' } }],
      备注: 'baseinfo',
    }
    // 路径命中（baseUrl）排在仅值命中（备注 → baseinfo）之前
    const byPath = searchVariableCandidates(root, 'BASE')
    expect(byPath.map((c) => c.path)).toEqual(['baseUrl', '备注'])
    // 仅值命中
    expect(searchVariableCandidates(root, '1212').map((c) => c.path)).toEqual(['贷款[0].贷款编号'])
    // 中文路径匹配
    expect(searchVariableCandidates(root, '姓名').map((c) => c.path)).toEqual(['贷款[0].主贷人.姓名'])
    // 空关键字 / 空树
    expect(searchVariableCandidates(root, '   ')).toEqual([])
    expect(searchVariableCandidates(null, 'a')).toEqual([])
    // 结果上限
    expect(searchVariableCandidates(root, 'e', 1)).toHaveLength(1)
  })

  it('带来源的虚拟树：结果路径保留 case. / env. 前缀并带 source；普通树无来源', () => {
    const namespaced = namespacedTree(
      { 订单: { 编号: '1001' } },
      { baseUrl: 'http://uat', 订单: { 编号: '2002' } },
    )
    const hits = searchVariableCandidates(namespaced, '编号')
    expect(hits.map((c) => c.path)).toEqual(['case.订单.编号', 'env.订单.编号'])
    expect(hits.map((c) => c.source)).toEqual(['case', 'env'])
    expect(hits[0]).toMatchObject({ label: 'case.订单.编号', kind: 'leaf', value: '1001' })

    const plain = searchVariableCandidates({ baseUrl: 'http://uat' }, 'base')
    expect(plain).toEqual([{ label: 'baseUrl', kind: 'leaf', path: 'baseUrl', value: 'http://uat', source: undefined }])
  })
})

describe('替换预览', () => {
  it('已替换 / 未解析分段，值与来源来自解析结果', () => {
    const res = resolution({ 贷款编号: '1212' }, ['nope'])
    expect(resolvePreview('编号 ${贷款编号} 未知 ${nope}', res)).toEqual([
      { kind: 'text', text: '编号 ' },
      { kind: 'replaced', text: '1212', name: '贷款编号', source: 'env' },
      { kind: 'text', text: ' 未知 ' },
      { kind: 'unresolved', text: '${nope}', name: 'nope' },
    ])
  })

  it('相邻占位符各自独立分段；无解析结果时全为未解析', () => {
    const segs = resolvePreview('${a}${b}', null)
    expect(segs).toEqual([
      { kind: 'unresolved', text: '${a}', name: 'a' },
      { kind: 'unresolved', text: '${b}', name: 'b' },
    ])
    expect(resolvePreviewText('x ${a}', resolution({ a: '1' }))).toBe('x 1')
  })

  it('转义按字面量输出', () => {
    expect(resolvePreviewText('$${a}', resolution({ a: '1' }))).toBe('${a}')
  })
})

describe('其他工具', () => {
  it('isTestUrlAcceptable：http(s) 或以占位符开头', () => {
    expect(isTestUrlAcceptable('https://a.com')).toBe(true)
    expect(isTestUrlAcceptable('${baseUrl}/order')).toBe(true)
    expect(isTestUrlAcceptable('a.com')).toBe(false)
    expect(isTestUrlAcceptable('')).toBe(false)
  })

  it('buildParamOverrides：留空不覆盖', () => {
    expect(buildParamOverrides([{ name: 'a', value: '1' }, { name: 'b', value: '' }, { name: 'c', value: null }])).toEqual({ a: '1' })
  })

  it('environmentTree：解析失败返回空对象', () => {
    expect(environmentTree({ id: 'e', projectId: 'p', name: 'SIT', variables: '{"a":1}' })).toEqual({ a: 1 })
    expect(environmentTree({ id: 'e', projectId: 'p', name: 'SIT', variables: 'bad json' })).toEqual({})
    expect(environmentTree(null)).toEqual({})
  })

  it('stripLineComments：录制脚本整行注释里的示例占位符（如头部说明里的 ${name}）不算引用，代码里的仍算', () => {
    const script = [
      '//       脚本中的 ${name} 为用例参数占位符',
      '  // 缩进的整行注释 ${commented}',
      'await stp.goto(page, "https://x.com/${id}");',
    ].join('\n')
    expect(placeholderNames(stripLineComments(script))).toEqual(['id'])
    expect(stripLineComments('')).toBe('')
    expect(stripLineComments(null)).toBe('')
  })

  it('replaceLiteralWithPlaceholder：把取值改成 ${变量}，只替换完整出现的片段（字母数字边界），已是占位符的地方不动', () => {
    expect(replaceLiteralWithPlaceholder('输入手机号13800138000后点击查询', '13800138000', 'mobile'))
      .toBe('输入手机号${mobile}后点击查询')
    expect(replaceLiteralWithPlaceholder('金额为abc元，编号abc123', 'abc', 'code')).toBe('金额为${code}元，编号abc123')
    expect(replaceLiteralWithPlaceholder('打开 ${mobile} 页面', 'mobile', 'mobile')).toBe('打开 ${mobile} 页面')
    expect(replaceLiteralWithPlaceholder('a.b.b', '.', 'x')).toBe('a${x}b${x}b')
    expect(replaceLiteralWithPlaceholder('无匹配', 'zzz', 'x')).toBe('无匹配')
  })
})
