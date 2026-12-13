import fs from 'node:fs/promises';
import path from 'node:path';

/**
 * 启动期运行态残留清理
 *
 * Midscene 每一步都会向 midscene_run/ 写入定位缓存、dump（截图/元素快照）与下载文件，
 * 这些内容在执行结束后由 Worker 回传平台（缓存/报告均已入库），本地副本没有再被读取的场景，
 * 但此前从未清理，长期运行会持续占用磁盘。引擎每次启动时清理上次残留。
 *
 * 刻意不清理：
 *   - midscene_run/report —— 报告由 reports/cleanup.ts 按 REPORT_MAX_AGE_DAYS 保留期管理；
 *   - 任何不在约定清单内的目录/文件。
 */
const RUNTIME_SUBDIRS = ['cache', 'dump', 'downloads'] as const;
const TMP_DIR_PREFIX = '_tmp_';

/** 计算需要清理的路径（纯计算，不做 IO 删除；目录不存在时自动跳过） */
export async function resolveRuntimeArtifacts(cwd: string = process.cwd()): Promise<string[]> {
  const out: string[] = [];
  for (const sub of RUNTIME_SUBDIRS) {
    const p = path.join(cwd, 'midscene_run', sub);
    if (await isDir(p)) out.push(p);
  }
  let entries: string[] = [];
  try {
    entries = await fs.readdir(cwd);
  } catch {
    return out;
  }
  for (const name of entries) {
    if (!name.startsWith(TMP_DIR_PREFIX)) continue;
    const p = path.join(cwd, name);
    if (await isDir(p)) out.push(p);
  }
  return out;
}

/** 删除运行态残留，返回实际删除的路径；任何单项失败只忽略该项，不抛出 */
export async function cleanupRuntimeArtifacts(cwd: string = process.cwd()): Promise<string[]> {
  const targets = await resolveRuntimeArtifacts(cwd);
  const removed: string[] = [];
  for (const p of targets) {
    try {
      await fs.rm(p, { recursive: true, force: true });
      removed.push(p);
    } catch {
      // 清理失败不影响启动
    }
  }
  return removed;
}

async function isDir(p: string): Promise<boolean> {
  try {
    return (await fs.stat(p)).isDirectory();
  } catch {
    return false;
  }
}
