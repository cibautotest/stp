import { describe, it, expect } from 'vitest'
import { resolveProjectName } from './projectName'

const projects = [
  { id: 'p1', name: '测试' },
  { id: 'p2', name: '111' },
]

describe('resolveProjectName', () => {
  it('按用例所属项目 ID 取项目名', () => {
    expect(resolveProjectName('p2', projects, { id: 'p1', name: '测试' })).toBe('111')
  })

  it('项目列表里找不到时，用例属于当前项目则显示当前项目名', () => {
    expect(resolveProjectName('p1', [], { id: 'p1', name: '测试' })).toBe('测试')
  })

  it('既查不到项目也不是当前项目时，不再显示“默认项目”', () => {
    expect(resolveProjectName('p9', projects, { id: 'p1', name: '测试' })).toBe('未知项目')
    expect(resolveProjectName(undefined, projects, { id: 'p1', name: '测试' })).toBe('未知项目')
  })
})
