import type { Project } from '@/types'

/**
 * 取用例所属项目的名称。
 * 用例接口只返回 projectId，不返回项目名；项目列表由调用方提供（应为全量）。
 * @param projectId 用例所属项目 ID
 * @param projects 已加载的项目列表
 * @param current 当前选中的项目（项目列表尚未加载完整时的兜底）
 */
export function resolveProjectName(
  projectId: string | null | undefined,
  projects: Pick<Project, 'id' | 'name'>[],
  current?: Pick<Project, 'id' | 'name'> | null,
): string {
  if (!projectId) return '未知项目'
  const matched = projects.find((p) => p.id === projectId)
  if (matched) return matched.name
  return current && current.id === projectId ? current.name : '未知项目'
}
