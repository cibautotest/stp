export interface CaseDirectoryLike {
  id: string
  name: string
  parentId?: string | null
}

/** 目录 id → 完整路径（祖先名称用 " / " 连接）；找不到返回空串，parentId 成环时安全终止 */
export function resolveDirectoryPath(
  directories: readonly CaseDirectoryLike[],
  directoryId?: string | null,
): string {
  if (!directoryId) return ''
  const byId = new Map(directories.map(dir => [dir.id, dir]))
  const names: string[] = []
  const seen = new Set<string>()
  let current = byId.get(directoryId)
  while (current && !seen.has(current.id)) {
    seen.add(current.id)
    if (current.name) names.unshift(current.name)
    current = current.parentId ? byId.get(current.parentId) : undefined
  }
  return names.join(' / ')
}
