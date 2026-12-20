/**
 * 根据 agent.runYaml 的返回结果判定 YAML 执行的总状态。
 *
 * Midscene 1.12.2 的 runYaml 在任务出错时多数会直接抛异常（由 Worker 置为 failed），
 * 但 continueOnError: true 等场景下失败不会抛出，结果里会留下 pass=false 或 error 的痕迹。
 * 此函数只做保守判定：仅当结果项明确表达失败时返回 failed。
 */
export type YamlRunStatus = 'completed' | 'failed';

export function isFailedYamlItem(item: unknown): boolean {
  if (!item || typeof item !== 'object') return false;
  const record = item as Record<string, unknown>;
  if (record.status === 'error' || record.status === 'failed') return true;
  if (record.error) return true;
  if (record.pass === false) return true;
  if (Array.isArray(record.steps) && record.steps.some(isFailedYamlItem)) return true;
  return false;
}

export function deriveYamlRunStatus(runResult: unknown): YamlRunStatus {
  const result = (runResult as { result?: unknown } | undefined)?.result;
  if (!result || typeof result !== 'object') return 'completed';

  const items: unknown[] = Array.isArray(result) ? result : Object.values(result as Record<string, unknown>);
  return items.some(isFailedYamlItem) ? 'failed' : 'completed';
}
