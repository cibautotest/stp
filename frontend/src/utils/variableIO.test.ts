import { describe, it, expect } from 'vitest'
import {
  importFileKind,
  decodeFile,
  detectDelimiter,
  parseCsv,
  csvCell,
  mapTableRows,
  columnLabel,
  columnIndex,
  detectIndexBase,
  shiftArrayIndices,
  mergeTrees,
  importImpact,
  mergeRowsForValidation,
  parseJsonText,
  unsafeNumbersInText,
  treeToCsv,
  treeToJson,
  hasEmptyContainer,
  exportFileName,
} from './variableIO'
import { buildTree, type JsonObject } from './variableTree'

/**
 * 变量导入/导出纯函数单测。
 * 覆盖：扩展名判定、编码探测、分隔符探测、CSV 解析、表格映射、深合并、影响统计、JSON 解析、导出。
 */

describe('扩展名判定', () => {
  it('json / excel / csv / 未知', () => {
    expect(importFileKind('a.JSON')).toBe('json')
    expect(importFileKind('变量.xlsx')).toBe('excel')
    expect(importFileKind('变量.xls')).toBe('excel')
    expect(importFileKind('b.csv')).toBe('csv')
    expect(importFileKind('b.txt')).toBe('csv')
    expect(importFileKind('c.png')).toBe('unknown')
  })
})

describe('编码探测', () => {
  const utf8 = (s: string) => new TextEncoder().encode(s).buffer as ArrayBuffer

  it('UTF-8（含 BOM）自动识别', () => {
    const raw = new TextEncoder().encode('变量,值')
    const withBom = new Uint8Array(raw.length + 3)
    withBom.set([0xef, 0xbb, 0xbf])
    withBom.set(raw, 3)
    const out = decodeFile(withBom.buffer as ArrayBuffer)
    expect(out.encoding).toBe('utf-8')
    expect(out.text.replace(/^\uFEFF/, '')).toBe('变量,值')
  })

  it('GBK 回退（UTF-8 严格解码失败时）', () => {
    // "变量" 的 GBK 字节：B1 E4 C1 BF
    const bytes = new Uint8Array([0xb1, 0xe4, 0xc1, 0xbf])
    expect(decodeFile(bytes.buffer as ArrayBuffer).text).toBe('变量')
    expect(decodeFile(bytes.buffer as ArrayBuffer).encoding).toBe('gbk')
  })

  it('手动指定 GBK / UTF-8 时不再探测', () => {
    const bytes = new Uint8Array([0xb1, 0xe4])
    expect(decodeFile(bytes.buffer as ArrayBuffer, 'utf-8').encoding).toBe('utf-8')
    expect(decodeFile(utf8('abc'), 'gbk').encoding).toBe('gbk')
  })

  it('UTF-16LE 带 BOM', () => {
    const bytes = new Uint8Array([0xff, 0xfe, 0x61, 0x00])
    expect(decodeFile(bytes.buffer as ArrayBuffer).encoding).toBe('utf-16le')
    expect(decodeFile(bytes.buffer as ArrayBuffer).text).toBe('a')
  })
})

describe('分隔符与 CSV 解析', () => {
  it('自动探测逗号 / 分号 / 制表符', () => {
    expect(detectDelimiter('a,b\n1,2')).toBe(',')
    expect(detectDelimiter('a;b\n1;2')).toBe(';')
    expect(detectDelimiter('a\tb\n1\t2')).toBe('\t')
    expect(detectDelimiter('单列\n1')).toBe(',')
  })

  it('引号内的分隔符不计入探测', () => {
    expect(detectDelimiter('"a,b";c\n"1,2";3')).toBe(';')
  })

  it('引号包裹、"" 转义、CRLF、单元格内换行', () => {
    const text = '变量名,变量值\r\n"a,b","他说道""你好"""\r\n"multi","x\r\ny"\r\n'
    expect(parseCsv(text)).toEqual([
      ['变量名', '变量值'],
      ['a,b', '他说道"你好"'],
      ['multi', 'x\r\ny'],
    ])
  })

  it('空单元格与末尾换行', () => {
    expect(parseCsv('a,b,\n1,,3\n')).toEqual([['a', 'b', ''], ['1', '', '3']])
  })

  it('csvCell 转义', () => {
    expect(csvCell('abc')).toBe('abc')
    expect(csvCell('a,b')).toBe('"a,b"')
    expect(csvCell('a"b')).toBe('"a""b"')
    expect(csvCell('a\nb')).toBe('"a\nb"')
  })
})

describe('表格 → 路径行', () => {
  const matrix = [
    ['变量名', '变量值'],
    ['贷款[0].贷款编号', '1212'],
    ['', ''],
    ['  贷款[0].主贷人.姓名  ', '444'],
    ['', '仅有值'],
  ]

  it('忽略首行、跳过全空行、路径 trim', () => {
    const rows = mapTableRows(matrix, { skipRows: 1, nameCol: 0, valueCol: 1 })
    expect(rows).toEqual([
      { path: '贷款[0].贷款编号', value: '1212', line: 2 },
      { path: '贷款[0].主贷人.姓名', value: '444', line: 4 },
      { path: '', value: '仅有值', line: 5 },
    ])
  })

  it('skipRows = 0 时表头也当数据', () => {
    const rows = mapTableRows(matrix, { skipRows: 0, nameCol: 0, valueCol: 1 })
    expect(rows[0]).toEqual({ path: '变量名', value: '变量值', line: 1 })
  })

  it('列字母 ↔ 列序号', () => {
    expect(columnLabel(0)).toBe('A')
    expect(columnLabel(25)).toBe('Z')
    expect(columnLabel(26)).toBe('AA')
    expect(columnIndex('A')).toBe(0)
    expect(columnIndex('aa')).toBe(26)
    expect(columnIndex('1')).toBe(-1)
  })
})

describe('合并与影响统计', () => {
  const existing: JsonObject = { baseUrl: 'http://uat', 贷款: [{ 贷款编号: '1', 姓名: '甲' }] }

  it('对象递归合并、数组整体替换', () => {
    const incoming: JsonObject = { 贷款: [{ 贷款编号: '9' }], 新变量: 'x' }
    const out = mergeTrees(existing, incoming)
    expect(out.baseUrl).toBe('http://uat')
    expect(out.新变量).toBe('x')
    // 数组整体替换：旧的"姓名"不会残留
    expect(out.贷款).toEqual([{ 贷款编号: '9' }])
  })

  it('类型互斥时整体替换', () => {
    const out = mergeTrees({ a: { b: '1' } }, { a: 'text' })
    expect(out.a).toBe('text')
    expect(mergeTrees({ a: 'text' }, { a: { b: '1' } }).a).toEqual({ b: '1' })
  })

  it('影响统计：新增 / 覆盖', () => {
    const impact = importImpact(existing, { baseUrl: 'http://sit', 新变量: 'x' })
    expect(impact).toEqual({ added: 1, overwritten: 1, leaves: 2 })
  })

  it('合并校验行：被覆盖的旧行剔除，offset 指向导入行', () => {
    const imported = [{ path: 'baseUrl', value: 'http://sit' }, { path: '贷款[0].姓名', value: '乙' }]
    const { rows, offset } = mergeRowsForValidation(existing, imported)
    expect(offset).toBe(1) // 只剩 贷款[0].贷款编号 一条旧行
    expect(rows[0]).toEqual({ path: '贷款[0].贷款编号', value: '1' })
    expect(rows.slice(offset)).toEqual(imported)
  })
})

describe('数组下标基数（仅导入期换算）', () => {
  const rows = (paths: string[]) => paths.map((path, i) => ({ path, value: `v${i}`, line: i + 2 }))

  it('探测：全部从 1 开始 → 建议 1；含 0 → 建议 0', () => {
    expect(detectIndexBase(['贷款[1].贷款编号', '贷款[2].贷款编号']).suggestion).toBe(1)
    expect(detectIndexBase(['贷款[1].贷款编号', '贷款[2].贷款编号']).oneBased).toEqual(['贷款'])
    expect(detectIndexBase(['贷款[0].贷款编号']).suggestion).toBe(0)
    // 混合书写：有 0 也有 1 → 不自动切到 1（避免静默改数据）
    expect(detectIndexBase(['贷款[0].贷款编号', '贷记[1].编号']).suggestion).toBe(0)
    expect(detectIndexBase(['baseUrl']).suggestion).toBe(0)
  })

  it('嵌套数组分别统计父路径', () => {
    const d = detectIndexBase(['贷款[1].明细[1].金额'])
    expect(d.oneBased.sort()).toEqual(['贷款', '贷款[1].明细'])
    expect(d.suggestion).toBe(1)
  })

  it('base=0 原样返回', () => {
    const out = shiftArrayIndices(rows(['贷款[1].贷款编号']), 0)
    expect(out.rows[0].path).toBe('贷款[1].贷款编号')
    expect(out.errors).toEqual([])
  })

  it('base=1 全部下标减 1，行号保持不变', () => {
    const out = shiftArrayIndices(rows(['贷款[1].贷款编号', '贷款[2].主贷人.姓名']), 1)
    expect(out.rows.map((r) => r.path)).toEqual(['贷款[0].贷款编号', '贷款[1].主贷人.姓名'])
    expect(out.rows.map((r) => r.line)).toEqual([2, 3])
    expect(out.errors).toEqual([])
  })

  it('base=1 出现 [0] 报错并指出行号', () => {
    const out = shiftArrayIndices(rows(['贷款[0].贷款编号']), 1)
    expect(out.errors).toHaveLength(1)
    expect(out.errors[0].line).toBe(2)
    expect(out.errors[0].message).toContain('[0]')
  })

  it('换算后能通过 buildTree（1 起的首元素变成合法 [0]）', () => {
    const shifted = shiftArrayIndices(rows(['贷款[1].贷款编号']), 1)
    const built = buildTree(shifted.rows.map((r) => ({ path: r.path, value: r.value })))
    expect(built.firstError).toBeNull()
    expect(JSON.stringify(built.root)).toContain('贷款')
  })
})

describe('JSON 文本导入', () => {
  it('合法对象 → 归一化树（值全字符串）', () => {
    const { root, error } = parseJsonText('{"n":1,"b":true,"z":null,"arr":[1]}')
    expect(error).toBeNull()
    expect(root).toEqual({ n: '1', b: 'true', z: 'null', arr: ['1'] })
  })

  it('语法错误 / 顶层非对象 / 空文件', () => {
    expect(parseJsonText('{a:1}').error).toContain('JSON 语法错误')
    expect(parseJsonText('[1,2]').error).toContain('顶层必须是 JSON 对象')
    expect(parseJsonText('   ').error).toContain('文件内容为空')
  })

  it('BOM 前缀不影响解析', () => {
    expect(parseJsonText('\uFEFF{"a":1}').root).toEqual({ a: '1' })
  })

  it('超长未加引号数字告警', () => {
    expect(unsafeNumbersInText('{"id":1212345678901234567}')).toEqual(['1212345678901234567'])
    expect(unsafeNumbersInText('{"id":"1212345678901234567"}')).toEqual([])
    expect(unsafeNumbersInText('{"id":1212}')).toEqual([])
  })
})

describe('导出', () => {
  const tree: JsonObject = { baseUrl: 'http://uat', 贷款: [{ 贷款编号: '1212', 备注: '含,逗号' }] }

  it('CSV：表头 + 一行一个叶子，逗号值加引号', () => {
    expect(treeToCsv(tree)).toBe(['变量名,变量值', 'baseUrl,http://uat', '贷款[0].贷款编号,1212', '贷款[0].备注,"含,逗号"'].join('\r\n'))
  })

  it('JSON：格式化输出', () => {
    expect(treeToJson(tree)).toContain('\n  "baseUrl": "http://uat"')
    expect(treeToJson(null)).toBe('{}')
  })

  it('空容器检测', () => {
    expect(hasEmptyContainer({ a: {} })).toBe(true)
    expect(hasEmptyContainer({ a: [] })).toBe(true)
    expect(hasEmptyContainer({ a: { b: '1' } })).toBe(false)
  })

  it('文件名：非法字符替换 + 时间戳', () => {
    const now = new Date(2026, 11, 1, 9, 5)
    expect(exportFileName('SIT/A 环境', 'csv', now)).toBe('SIT_A_环境-变量-20261201-0905.csv')
    expect(exportFileName('', 'json', now)).toBe('环境-变量-20261201-0905.json')
  })
})
