import { afterEach, describe, expect, it } from 'vitest'
import {
  caseVariablesTree,
  environmentTree,
  isNamespacedRoot,
  insertTextFor,
  namespacedTree,
  placeholderReasonOf,
  rewritePlaceholder,
  rewriteSuggestionOf,
  setActiveVariables,
  splitVariableName,
  suggestPaths,
  subtreeOf,
  variableSourceOf,
} from './placeholder'
import type { PlaceholderResolution } from '@/types'

/**
 * 用例变量相关的前端纯逻辑（openspec/changes/case-variables）：
 * 来源前缀拆分、带来源的虚拟变量树、顶层合并联想、本地状态判定、改写建议。
 */
const envTree = environmentTree({
  id: 'e1',
  name: 'UAT',
  baseUrl: 'http://uat',
  variables: '{"baseUrl":"http://uat","客户":{"姓名":"李四"},"柜员":"t001"}',
} as never)
const caseTree = caseVariablesTree('{"订单":{"编号":"1001"},"客户":{"姓名":"张三"}}')
const root = namespacedTree(caseTree, envTree)
const noCtx = { prefix: '', segment: '', mode: 'key' as const, from: 0 }

describe('splitVariableName / variableSourceOf', () => {
  it('case. / env. 之后还有内容才算前缀', () => {
    expect(splitVariableName('case.订单.编号')).toEqual({ source: 'case', path: '订单.编号' })
    expect(splitVariableName('env.baseUrl')).toEqual({ source: 'env', path: 'baseUrl' })
    expect(splitVariableName('case')).toBeNull()
    expect(splitVariableName('env.')).toBeNull()
    expect(splitVariableName('caseWorker.id')).toBeNull()
  })

  it('不带前缀的名字视为环境变量', () => {
    expect(variableSourceOf('baseUrl')).toBe('env')
    expect(variableSourceOf('case.a')).toBe('case')
    expect(variableSourceOf('env.a')).toBe('env')
  })
})

describe('namespacedTree', () => {
  it('标记为带来源的树，两个分组分别是用例变量与环境变量', () => {
    expect(isNamespacedRoot(root)).toBe(true)
    expect(isNamespacedRoot(envTree)).toBe(false)
    expect(Object.keys(root)).toEqual(['case', 'env'])
    expect(subtreeOf(root, 'case')).toEqual(caseTree)
    expect(subtreeOf(envTree, 'case')).toBeNull()
  })

  it('用例变量 JSON 非法时得到空对象', () => {
    expect(caseVariablesTree(null)).toEqual({})
    expect(caseVariablesTree('not json')).toEqual({})
    expect(caseVariablesTree('[1]')).toEqual({})
  })
})

describe('suggestPaths：顶层合并两套变量并标注来源', () => {
  it('输入 ${ 后同时列出用例变量与环境变量的顶层键，路径带前缀', () => {
    const paths = suggestPaths(root, noCtx)
    expect(paths.map((c) => c.path).sort()).toEqual(['case.客户', 'case.订单', 'env.baseUrl', 'env.柜员', 'env.客户'].sort())
    expect(paths.find((c) => c.path === 'case.订单')?.source).toBe('case')
    expect(paths.find((c) => c.path === 'env.柜员')?.source).toBe('env')
    expect(paths.find((c) => c.path === 'env.柜员')?.kind).toBe('leaf')
  })

  it('只有一套变量时只列那一套', () => {
    const onlyCase = namespacedTree(caseTree, {})
    expect(suggestPaths(onlyCase, noCtx).every((c) => c.source === 'case')).toBe(true)
    const onlyEnv = namespacedTree({}, envTree)
    expect(suggestPaths(onlyEnv, noCtx).every((c) => c.source === 'env')).toBe(true)
  })

  it('前缀内继续逐级补全：${case.订单. → 编号', () => {
    const paths = suggestPaths(root, { prefix: 'case.订单', segment: '', mode: 'key', from: 0 })
    expect(paths).toHaveLength(1)
    expect(paths[0]).toMatchObject({ label: '编号', path: 'case.订单.编号', kind: 'leaf', source: 'case' })
  })

  it('按输入片段过滤：输入 c 时只剩 case 组的键', () => {
    const paths = suggestPaths(root, { prefix: '', segment: 'c', mode: 'key', from: 0 })
    expect(paths).toHaveLength(0)
    const typed = suggestPaths(root, { prefix: '', segment: '订', mode: 'key', from: 0 })
    expect(typed.map((c) => c.path)).toEqual(['case.订单'])
  })

  it('纯环境变量树保持原有行为（路径不带前缀）', () => {
    const paths = suggestPaths(envTree, noCtx)
    expect(paths.map((c) => c.path)).toContain('baseUrl')
    expect(paths.every((c) => c.source === undefined)).toBe(true)
  })
})

describe('insertTextFor', () => {
  it('顶层合并联想插入的是带前缀的路径', () => {
    const pick = suggestPaths(root, noCtx).find((c) => c.path === 'env.柜员')!
    expect(insertTextFor(pick, noCtx)).toBe('env.柜员}')
    const obj = suggestPaths(root, noCtx).find((c) => c.path === 'case.订单')!
    expect(insertTextFor(obj, noCtx)).toBe('case.订单.')
  })

  it('前缀内只插入当前层级', () => {
    const ctx = { prefix: 'case.订单', segment: '', mode: 'key' as const, from: 0 }
    const pick = suggestPaths(root, ctx)[0]
    expect(insertTextFor(pick, ctx)).toBe('编号}')
  })

  it('纯环境变量树的插入文本不变', () => {
    const pick = suggestPaths(envTree, noCtx).find((c) => c.path === 'baseUrl')!
    expect(insertTextFor(pick, noCtx)).toBe('baseUrl}')
  })
})

describe('本地状态判定与改写建议', () => {
  afterEach(() => setActiveVariables(null))

  it('带来源的树：case. 查用例变量，不带前缀只查环境变量', () => {
    setActiveVariables(root)
    expect(placeholderReasonOf('case.订单.编号')).toBe('')
    expect(placeholderReasonOf('case.柜员')).toContain('路径不存在')
    expect(placeholderReasonOf('env.柜员')).toBe('')
    expect(placeholderReasonOf('柜员')).toBe('')
    expect(placeholderReasonOf('订单.编号')).not.toBe('')
  })

  it('不带前缀的引用在环境里没有、用例变量里有同路径时提示可改写', () => {
    setActiveVariables(root)
    expect(placeholderReasonOf('客户.姓名')).toBe('')
    const res: PlaceholderResolution = {
      values: {},
      sources: {},
      unresolved: ['订单.编号'],
      unresolvedReasons: { '订单.编号': '路径不存在或无值' },
      suggestions: { '订单.编号': 'case.订单.编号' },
      levels: {},
    }
    expect(placeholderReasonOf('订单.编号', res)).toContain('case.订单.编号')
    expect(rewriteSuggestionOf('订单.编号', res)).toBe('case.订单.编号')
    expect(rewriteSuggestionOf('柜员', res)).toBeNull()
  })
})

describe('rewritePlaceholder', () => {
  it('只改写整名匹配且未转义的占位符', () => {
    expect(rewritePlaceholder('输入 ${订单.编号}，备注 $${订单.编号} ${订单.编号}', '订单.编号', 'case.订单.编号'))
      .toBe('输入 ${case.订单.编号}，备注 $${订单.编号} ${case.订单.编号}')
    expect(rewritePlaceholder('${a}', 'a.b', 'case.a.b')).toBe('${a}')
  })
})
