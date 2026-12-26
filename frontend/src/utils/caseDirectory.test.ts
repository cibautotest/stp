import { describe, it, expect } from 'vitest'
import { resolveDirectoryPath } from './caseDirectory'

const dirs = [
  { id: 'root', name: '贷款业务' },
  { id: 'child', name: '申请流程', parentId: 'root' },
  { id: 'leaf', name: '对公有' },
]
const nested = [
  ...dirs.map(d => (d.id === 'leaf' ? { ...d, parentId: 'child' } : d)),
]

describe('resolveDirectoryPath', () => {
  it('空 id 或找不到目录时返回空串', () => {
    expect(resolveDirectoryPath(dirs, '')).toBe('')
    expect(resolveDirectoryPath(dirs, null)).toBe('')
    expect(resolveDirectoryPath(dirs, 'missing')).toBe('')
  })

  it('顶层目录返回自身名称', () => {
    expect(resolveDirectoryPath(dirs, 'root')).toBe('贷款业务')
  })

  it('子目录返回 父 / 子 路径', () => {
    expect(resolveDirectoryPath(nested, 'child')).toBe('贷款业务 / 申请流程')
    expect(resolveDirectoryPath(nested, 'leaf')).toBe('贷款业务 / 申请流程 / 对公有')
  })

  it('父目录缺失时回退到自身名称', () => {
    const broken = [{ id: 'a', name: '孤儿子目录', parentId: 'missing' }]
    expect(resolveDirectoryPath(broken, 'a')).toBe('孤儿子目录')
  })

  it('parentId 成环时安全终止，不会死循环', () => {
    const cyclic = [
      { id: 'a', name: 'A', parentId: 'b' },
      { id: 'b', name: 'B', parentId: 'a' },
    ]
    expect(resolveDirectoryPath(cyclic, 'a')).toBe('B / A')
  })
})
