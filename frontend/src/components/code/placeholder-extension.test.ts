import { afterEach, describe, expect, it, vi } from 'vitest'
import { EditorState } from '@codemirror/state'
import { CompletionContext, type CompletionResult } from '@codemirror/autocomplete'
import {
  placeholderCompletionSource,
  renderCompletionSourceTag,
  type PlaceholderCompletionItem,
  type PlaceholderSearchState,
} from './placeholder-extension'
import { namespacedTree, SHOW_ALL_LABEL } from '@/utils/placeholder'

/**
 * 回归：CodeMirror 联想列表不显示变量来源标签。
 * Completion.type 只生成图标 class、不渲染文字，同名 key（用例变量 / 环境变量各有一份）无法区分。
 * 修复后候选项携带 source 字段，并由 renderCompletionSourceTag 渲染为可见标签。
 */
const variables = () => namespacedTree(
  { 客户: { 姓名: '张三' }, 订单: { 编号: '1001' } },
  { 客户: { 姓名: '李四' }, baseUrl: 'http://uat' },
)

const runSource = (doc = '${') => {
  const state = EditorState.create({ doc })
  const ctx = new CompletionContext(state, doc.length, false)
  return placeholderCompletionSource(variables)(ctx) as CompletionResult
}

describe('占位符联想来源标签', () => {
  afterEach(() => vi.unstubAllGlobals())

  const stubDocument = () => {
    vi.stubGlobal('document', { createElement: () => ({ className: '', textContent: '' }) })
  }

  it('顶层同名 key 各自带来源字段（用例变量 / 环境变量）', () => {
    const result = runSource('${')
    const items = result.options as PlaceholderCompletionItem[]
    const dup = items.filter((item) => item.label === '客户')
    expect(dup.map((item) => item.source).sort()).toEqual(['case', 'env'])
    expect(items.find((item) => item.label === 'baseUrl')?.source).toBe('env')
  })

  it('渲染出来源标签节点与文案', () => {
    stubDocument()
    const items = runSource('${').options as PlaceholderCompletionItem[]
    const dup = items.filter((item) => item.label === '客户')
    const tags = dup.map((item) => renderCompletionSourceTag(item) as unknown as { className: string; textContent: string })
    expect(tags).toEqual(expect.arrayContaining([
      expect.objectContaining({ className: 'cm-completionSource is-case', textContent: '用例变量' }),
      expect.objectContaining({ className: 'cm-completionSource is-env', textContent: '环境变量' }),
    ]))
  })

  it('无来源候选项不渲染标签：展示全部变量 / 纯环境变量树', () => {
    stubDocument()
    const state = EditorState.create({ doc: '${' })
    const showAllResult = placeholderCompletionSource(variables, { onShowAll: () => {} })(
      new CompletionContext(state, 2, false),
    ) as CompletionResult
    const showAll = showAllResult.options[0] as PlaceholderCompletionItem
    expect(renderCompletionSourceTag(showAll)).toBeNull()

    const envOnly = placeholderCompletionSource(() => ({ baseUrl: 'http://uat' }))(
      new CompletionContext(state, 2, false),
    ) as CompletionResult
    const envItem = envOnly.options[0] as PlaceholderCompletionItem
    expect(envItem.source).toBeUndefined()
    expect(renderCompletionSourceTag(envItem)).toBeNull()
  })

  it('顶部搜索词非空：在全部变量叶子中模糊搜索，返回完整路径候选并记录首项', () => {
    const search: PlaceholderSearchState = { keyword: '姓名', active: false, first: null }
    const state = EditorState.create({ doc: '${' })
    const result = placeholderCompletionSource(variables, { onShowAll: () => {}, search })(
      new CompletionContext(state, 2, false),
    ) as CompletionResult
    const items = result.options as PlaceholderCompletionItem[]
    expect(items[0].label).toBe(SHOW_ALL_LABEL)
    expect(items.slice(1).map((item) => item.label).sort()).toEqual(['case.客户.姓名', 'env.客户.姓名'].sort())
    expect(items.find((item) => item.label === 'case.客户.姓名')?.source).toBe('case')
    expect(items.find((item) => item.label === 'env.客户.姓名')?.source).toBe('env')
    expect(search.active).toBe(true)
    expect(search.first?.label).toBe(items[1].label)
  })

  it('顶部搜索词无匹配：保留弹窗并给出提示，无首项可插入', () => {
    const search: PlaceholderSearchState = { keyword: 'zzz', active: false, first: null }
    const state = EditorState.create({ doc: '${' })
    const result = placeholderCompletionSource(variables, { onShowAll: () => {}, search })(
      new CompletionContext(state, 2, false),
    ) as CompletionResult
    const items = result.options as PlaceholderCompletionItem[]
    expect(items.map((item) => item.label)).toEqual([SHOW_ALL_LABEL, '没有匹配的变量'])
    expect(search.first).toBeNull()
  })

  it('不在占位符内 / 空关键字无来源树时恢复默认行为', () => {
    const search: PlaceholderSearchState = { keyword: '', active: false, first: null }
    const noHit = placeholderCompletionSource(variables, { search })(
      new CompletionContext(EditorState.create({ doc: '普通文本' }), 4, false),
    )
    expect(noHit).toBeNull()
    expect(search.active).toBe(false)
  })
})
