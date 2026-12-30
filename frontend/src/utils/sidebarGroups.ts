/**
 * 侧边栏分组（工作台 / 测试资产 / 结果与分析 / 工具 / 设置）的展开收起规则。
 * 默认只展开工作台；用户的选择记在本地存储。与组件解耦，便于单测。
 */

export interface SidebarItem {
  path: string
  title: string
  /** Element Plus 图标组件名（全局注册） */
  icon: string
  /** 仅系统管理员可见 */
  sysadminOnly?: boolean
}

export interface SidebarGroup {
  key: string
  title: string
  items: SidebarItem[]
}

export const SIDEBAR_GROUPS_STORAGE_KEY = 'stp.sidebar.groups'
/** 默认只展开工作台 */
export const DEFAULT_OPEN_GROUPS: string[] = ['workbench']

/** 新增页面时在这里登记（侧边栏菜单是手写的，不由路由表生成） */
export const SIDEBAR_GROUPS: SidebarGroup[] = [
  {
    key: 'workbench', title: '工作台',
    items: [
      { path: '/home', title: '首页', icon: 'House' },
      { path: '/create', title: '创建测试', icon: 'Plus' },
    ],
  },
  {
    key: 'assets', title: '测试资产',
    items: [
      { path: '/cases', title: '用例管理', icon: 'Document' },
      { path: '/step-groups', title: '步骤资产', icon: 'Files' },
      { path: '/plans', title: '测试计划', icon: 'List' },
      { path: '/schedule-tasks', title: '定时任务', icon: 'Timer' },
    ],
  },
  {
    key: 'analysis', title: '结果与分析',
    items: [
      { path: '/reports/cases', title: '测试用例报告', icon: 'Tickets' },
      { path: '/reports/plans', title: '测试计划报告', icon: 'DataAnalysis' },
    ],
  },
  {
    key: 'tools', title: '工具',
    items: [
      { path: '/fault-simulation', title: '故障模拟', icon: 'Warning' },
      { path: '/plugins', title: '插件中心', icon: 'Download' },
    ],
  },
  {
    key: 'settings', title: '设置',
    items: [
      { path: '/project-settings', title: '项目设置', icon: 'Setting' },
      { path: '/profile', title: '个人设置', icon: 'User' },
      { path: '/nodes', title: '执行节点', icon: 'Cpu', sysadminOnly: true },
      { path: '/users', title: '用户管理', icon: 'Avatar', sysadminOnly: true },
      { path: '/config', title: '参数配置', icon: 'Tools', sysadminOnly: true },
    ],
  },
]

type StorageLike = Pick<Storage, 'getItem'>

/** 从本地存储恢复展开的分组；没存过或存坏了返回 null，由调用方使用默认值 */
export function readStoredOpenGroups(storage: StorageLike | null | undefined, groups: SidebarGroup[]): string[] | null {
  let raw: string | null | undefined
  // 本地存储被禁用（隐私模式）或不可用时读取会抛错：当作没存过
  try {
    raw = storage?.getItem(SIDEBAR_GROUPS_STORAGE_KEY)
  } catch {
    return null
  }
  if (!raw) return null
  try {
    const parsed: unknown = JSON.parse(raw)
    if (!Array.isArray(parsed)) return null
    const known = new Set(groups.map(g => g.key))
    return parsed.filter((key): key is string => typeof key === 'string' && known.has(key))
  } catch {
    return null
  }
}

/** 点击分组标题：展开 ↔ 收起，返回新数组 */
export function toggleOpenGroup(open: string[], key: string): string[] {
  return open.includes(key) ? open.filter(k => k !== key) : [...open, key]
}

/** 进入已收起分组里的页面时，自动展开该分组（其它分组保持用户的选择） */
export function autoOpenForPath(open: string[], groups: SidebarGroup[], path: string): string[] {
  const group = groups.find(g => g.items.some(item => item.path === path))
  if (!group || open.includes(group.key)) return open
  return [...open, group.key]
}

/** 某个分组当前要显示的菜单项 */
export function visibleSidebarItems(group: SidebarGroup, groupOpen: boolean, sidebarCollapsed: boolean, isSysadmin = false): SidebarItem[] {
  // 侧边栏整体收起后只剩图标，没有分组标题可点，所以所有菜单项都显示
  if (!groupOpen && !sidebarCollapsed) return []
  return group.items.filter(item => !item.sysadminOnly || isSysadmin)
}
