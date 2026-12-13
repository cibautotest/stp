import { describe, it, expect } from 'vitest'
import {
  SIDEBAR_COLLAPSE_STORAGE_KEY,
  NARROW_SCREEN_QUERY,
  readStoredCollapse,
  resolveSidebarCollapsed,
} from './sidebarCollapse'

describe('sidebarCollapse', () => {
  it('未手动操作过：窄屏（< 1440）自动收起，宽屏展开', () => {
    expect(resolveSidebarCollapsed(null, true)).toBe(true)
    expect(resolveSidebarCollapsed(null, false)).toBe(false)
    expect(NARROW_SCREEN_QUERY).toBe('(max-width: 1439px)')
  })

  it('手动操作过：以用户选择为准，不再跟随窗口宽度', () => {
    expect(resolveSidebarCollapsed(true, false)).toBe(true)
    expect(resolveSidebarCollapsed(false, true)).toBe(false)
  })

  it('从本地存储恢复用户选择：只有明确的 true / false 才生效', () => {
    expect(readStoredCollapse({ getItem: () => 'true' })).toBe(true)
    expect(readStoredCollapse({ getItem: () => 'false' })).toBe(false)
    expect(readStoredCollapse({ getItem: () => 'yes' })).toBeNull()
    expect(readStoredCollapse({ getItem: () => null })).toBeNull()
    expect(readStoredCollapse(null)).toBeNull()
  })

  it('存储键读取getItem收到的是约定键名', () => {
    let seen = ''
    readStoredCollapse({ getItem: (key) => { seen = key; return 'true' } })
    expect(seen).toBe(SIDEBAR_COLLAPSE_STORAGE_KEY)
  })
})
