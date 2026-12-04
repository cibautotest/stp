import { describe, it, expect } from 'vitest'
import {
  keyInvalidReason,
  parsePath,
  formatPath,
  flattenLeaves,
  lookupPath,
  validateTree,
  buildTree,
  rowsOfTree,
  normalizeTree,
  countLeaves,
  type LeafRow,
  type JsonObject,
} from './variableTree'

/**
 * 嵌套变量树工具单测。样例与后端 VariablePathTest 对应，任一侧新增用例必须同步另一侧。
 */
const loanTree = (): JsonObject => ({
  baseUrl: 'http://uat',
  n: 12,
  '贷款': [
    { '贷款编号': '1212', '贷款金额': 2222, '贷款期限（月）': '3333', '主贷人': { '姓名': '444' } },
  ],
})

describe('key / 路径语法', () => {
  it('合法：中文 / 空格 / 全角括号 / 数组下标', () => {
    expect(keyInvalidReason('贷款期限（月）')).toBeNull()
    expect(keyInvalidReason('主 贷 人')).toBeNull()
    expect(parsePath('贷款[0].主贷人.姓名').ok).toBe(true)
    expect(parsePath('贷款[10].贷款期限（月）').ok).toBe(true)
  })

  it('非法 key：半角括号 / 引号 / 反引号 / 点 / $ / 空白', () => {
    expect(keyInvalidReason('贷款(月)')).toContain('不能包含字符')
    expect(keyInvalidReason('a"b')).not.toBeNull()
    expect(keyInvalidReason('a`b')).not.toBeNull()
    expect(keyInvalidReason('a.b')).not.toBeNull()
    expect(keyInvalidReason('a$b')).not.toBeNull()
    expect(keyInvalidReason('   ')).not.toBeNull()
  })

  it('非法路径：空段 / 结尾点 / 前导零 / 负数 / 未闭合下标', () => {
    expect(parsePath('')).toEqual({ ok: false, reason: '路径不能为空' })
    expect(parsePath('a..b').ok).toBe(false)
    expect(parsePath('a.').ok).toBe(false)
    expect(parsePath('[0].a').ok).toBe(false)
    expect(parsePath('贷款[01].x').ok).toBe(false)
    expect(parsePath('贷款[-1].x').ok).toBe(false)
    expect(parsePath('贷款[0').ok).toBe(false)
  })

  it('段列表 ↔ 规范路径互转', () => {
    const parsed = parsePath('贷款[1].主贷人.姓名')
    expect(parsed.ok).toBe(true)
    if (parsed.ok) expect(formatPath(parsed.segments)).toBe('贷款[1].主贷人.姓名')
  })
})

describe('展开 / 求值', () => {
  it('扁平化：嵌套对象展开为叶子路径，数字转字符串', () => {
    const rows = flattenLeaves(loanTree())
    const paths = rows.map((r) => r.path)
    expect(paths).toContain('贷款[0].贷款编号')
    expect(paths).toContain('贷款[0].主贷人.姓名')
    expect(rows.find((r) => r.path === '贷款[0].贷款金额')?.value).toBe('2222')
    expect(countLeaves(loanTree())).toBe(6)
  })

  it('空容器不产生叶子行，null 作为文本 "null" 保留', () => {
    expect(flattenLeaves({ a: {}, b: [] })).toEqual([])
    expect(flattenLeaves({ c: null })).toEqual([{ path: 'c', value: 'null' }])
  })

  it('求值：命中叶子 / 越界 / 非叶子 / 不存在 / 语法非法', () => {
    const tree = loanTree()
    expect(lookupPath(tree, '贷款[0].主贷人.姓名')).toEqual({ ok: true, value: '444' })

    const outOfRange = lookupPath(tree, '贷款[3].贷款编号')
    expect(outOfRange.ok).toBe(false)
    if (!outOfRange.ok) expect(outOfRange.kind).toBe('outOfRange')

    const notLeaf = lookupPath(tree, '贷款[0].主贷人')
    expect(notLeaf.ok).toBe(false)
    if (!notLeaf.ok) expect(notLeaf.kind).toBe('notLeaf')

    const missing = lookupPath(tree, 'nope.deep')
    expect(missing.ok).toBe(false)
    if (!missing.ok) expect(missing.kind).toBe('missing')

    const syntax = lookupPath(tree, '贷款[01]')
    expect(syntax.ok).toBe(false)
    if (!syntax.ok) expect(syntax.kind).toBe('syntax')
  })
})

describe('结构校验', () => {
  it('顶层必须是对象', () => {
    expect(validateTree([])).toContain('JSON 对象')
    expect(validateTree('x')).toContain('JSON 对象')
    expect(validateTree(loanTree())).toBeNull()
  })

  it('值长度 / 叶子数 / 深度上限', () => {
    expect(validateTree({ long: 'x'.repeat(1001) })).toContain('长度')
    const many: JsonObject = {}
    for (let i = 0; i <= 500; i++) many[`k${i}`] = 'v'
    expect(validateTree(many)).toContain('叶子节点')
    let deep: JsonObject = { leaf: 'v' }
    for (let i = 0; i < 11; i++) deep = { [`d${i}`]: deep }
    expect(validateTree(deep)).toContain('嵌套层级')
  })
})

const row = (path: string, value: string, raw?: unknown): LeafRow => ({ path, value, raw } as LeafRow)

describe('列表行 → 变量树', () => {

  it('正常构建：对象与数组', () => {
    const built = buildTree([
      row('贷款[0].贷款编号', '1212'),
      row('贷款[0].主贷人.姓名', '444'),
      row('baseUrl', 'http://uat'),
    ])
    expect(built.firstError).toBeNull()
    expect(built.root.baseUrl).toBe('http://uat')
    expect(JSON.stringify(built.root)).toContain('1212')
  })

  it('节点已是数组却用 "." 续接：给出可执行的修正建议', () => {
    const built = buildTree([row('贷款[0].贷款编号', '1212'), row('贷款.金额', '1234')])
    expect(built.firstError).toBeTruthy()
    expect(built.errors[1]).toContain('是数组')
    expect(built.errors[1]).toContain('贷款[0].金额')
    // 合法行仍然生效
    expect(JSON.stringify(built.root)).toContain('1212')
  })

  it('节点已是对象却用下标', () => {
    const built = buildTree([row('a.b', '1'), row('a[0]', '2')])
    expect(built.errors[1]).toContain('是对象')
  })

  it('跳号新增数组元素被拒绝（禁稀疏数组）', () => {
    const built = buildTree([row('贷款[0].贷款编号', '1212'), row('贷款[2].贷款编号', '3333')])
    expect(built.errors[1]).toContain('不能跳号新增')
  })

  it('重复路径 / 值再取下级 / 语法非法', () => {
    expect(buildTree([row('a', '1'), row('a', '2')]).errors[1]).toContain('路径重复')
    expect(buildTree([row('a', '1'), row('a.b', '2')]).errors[1]).toContain('已经是值')
    expect(buildTree([row('贷款[01].x', '1')]).errors[0]).toContain('前导零')
  })

  it('全空行忽略，有值无路径报错', () => {
    expect(buildTree([row('', '')]).firstError).toBeNull()
    expect(buildTree([row('', 'v')]).errors[0]).toContain('不能为空')
  })
})

describe('归一化（变量值一律字符串）', () => {
  it('数字 / 布尔 / null 全部转字符串，空容器保持', () => {
    const out = normalizeTree({ n: 12, f: 1.5, b: true, z: null, o: {}, a: [], list: [1, 'x'] }) as JsonObject
    expect(out.n).toBe('12')
    expect(out.f).toBe('1.5')
    expect(out.b).toBe('true')
    expect(out.z).toBe('null')
    expect(out.o).toEqual({})
    expect(out.a).toEqual([])
    expect(out.list).toEqual(['1', 'x'])
  })

  it('不修改入参，且可反复归一化', () => {
    const src: JsonObject = { n: 1 }
    normalizeTree(src)
    expect(src.n).toBe(1)
    expect(normalizeTree(normalizeTree(src))).toEqual({ n: '1' })
  })

  it('rowsOfTree 与 flattenLeaves 一致，均输出字符串', () => {
    const rows = rowsOfTree(loanTree())
    expect(rows.find((r) => r.path === '贷款[0].贷款金额')?.value).toBe('2222')
    expect(rowsOfTree({ z: null })[0].value).toBe('null')
  })
})
