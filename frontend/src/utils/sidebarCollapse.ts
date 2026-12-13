/**
 * 侧边栏折叠规则：未手动操作过时跟随窗口宽度（< 1440 自动收起），手动操作后以用户选择为准并记住。
 * 与组件解耦，便于单测。
 */
export const SIDEBAR_COLLAPSE_STORAGE_KEY = 'stp.sidebar.collapsed'
export const NARROW_SCREEN_QUERY = '(max-width: 1439px)'

type StorageLike = Pick<Storage, 'getItem'>

/** 从本地存储恢复用户的手动选择；只有明确的 'true' / 'false' 才生效，其余视为"未手动操作过" */
export function readStoredCollapse(storage: StorageLike | null | undefined): boolean | null {
  const stored = storage?.getItem(SIDEBAR_COLLAPSE_STORAGE_KEY)
  return stored === 'true' ? true : stored === 'false' ? false : null
}

/** manual 为 null 表示未手动操作过，此时由窗口宽度决定 */
export function resolveSidebarCollapsed(manual: boolean | null, narrowScreen: boolean): boolean {
  return manual ?? narrowScreen
}
