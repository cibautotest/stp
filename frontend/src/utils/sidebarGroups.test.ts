import { describe, it, expect } from 'vitest'
import {
  DEFAULT_OPEN_GROUPS,
  SIDEBAR_GROUPS_STORAGE_KEY,
  readStoredOpenGroups,
  toggleOpenGroup,
  autoOpenForPath,
  visibleSidebarItems,
  type SidebarGroup,
} from './sidebarGroups'

const groups: SidebarGroup[] = [
  { key: 'workbench', title: '工作台', items: [{ path: '/home', title: '首页', icon: 'House' }] },
  { key: 'assets', title: '测试资产', items: [{ path: '/cases', title: '用例管理', icon: 'Document' }, { path: '/plans', title: '测试计划', icon: 'List' }] },
  { key: 'settings', title: '设置', items: [{ path: '/profile', title: '个人设置', icon: 'User' }, { path: '/users', title: '用户管理', icon: 'Avatar', sysadminOnly: true }] },
]
const store = (value: string | null) => ({ getItem: () => value })

describe('readStoredOpenGroups', () => {
  it('没存过 → null（由调用方用默认值：只展开工作台）', () => {
    expect(readStoredOpenGroups(store(null), groups)).toBeNull()
    expect(readStoredOpenGroups(store('not json'), groups)).toBeNull()
    expect(readStoredOpenGroups(null, groups)).toBeNull()
    expect(DEFAULT_OPEN_GROUPS).toEqual(['workbench'])
  })

  it('存的是合法分组 → 保留顺序并过滤掉不存在的分组；全部收起时是空数组', () => {
    expect(readStoredOpenGroups(store('["assets","workbench"]'), groups)).toEqual(['assets', 'workbench'])
    expect(readStoredOpenGroups(store('["assets","gone"]'), groups)).toEqual(['assets'])
    expect(readStoredOpenGroups(store('[]'), groups)).toEqual([])
  })

  it('使用固定的存储键', () => {
    let seen = ''
    readStoredOpenGroups({ getItem: (key) => { seen = key; return '[]' } }, groups)
    expect(seen).toBe(SIDEBAR_GROUPS_STORAGE_KEY)
  })
})

describe('toggleOpenGroup / autoOpenForPath', () => {
  it('点击分组标题：展开 ↔ 收起，返回新数组', () => {
    const open = ['workbench']
    expect(toggleOpenGroup(open, 'assets')).toEqual(['workbench', 'assets'])
    expect(toggleOpenGroup(['workbench', 'assets'], 'workbench')).toEqual(['assets'])
    expect(open).toEqual(['workbench'])
  })

  it('进入已收起分组里的页面时自动展开该分组；已在展开分组里时不变', () => {
    expect(autoOpenForPath(['workbench'], groups, '/plans')).toEqual(['workbench', 'assets'])
    expect(autoOpenForPath(['workbench'], groups, '/home')).toEqual(['workbench'])
    expect(autoOpenForPath(['workbench'], groups, '/detail/123')).toEqual(['workbench'])
  })
})

describe('visibleSidebarItems', () => {
  it('展开的分组显示全部菜单项；收起的分组不显示；侧边栏整体收起（只剩图标）时全部显示', () => {
    expect(visibleSidebarItems(groups[1], true, true).map(i => i.path)).toEqual(['/cases', '/plans'])
    expect(visibleSidebarItems(groups[1], false, false)).toEqual([])
    expect(visibleSidebarItems(groups[1], false, true).map(i => i.path)).toEqual(['/cases', '/plans'])
  })

  it('仅管理员的菜单项对普通用户不显示', () => {
    expect(visibleSidebarItems(groups[2], true, false, true).map(i => i.path)).toEqual(['/profile', '/users'])
    expect(visibleSidebarItems(groups[2], true, false, false).map(i => i.path)).toEqual(['/profile'])
  })
})
