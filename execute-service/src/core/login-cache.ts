import fs from 'node:fs/promises';
import path from 'node:path';
import type { LoginMethodPayload } from '../models/test-case.js';
import { uploadCacheFile } from './cache-upload.js';
import { loginCacheIdFor } from './placeholder.js';
import { logger } from '../utils/logger.js';

/** 登录缓存文件的目录（相对于工作目录），与用例缓存同目录 */
export const CACHE_DIR = 'midscene_run/cache';

export function loginCachePath(loginCacheId: string, cwd: string = process.cwd()): string {
  return path.join(cwd, CACHE_DIR, `${loginCacheId}.cache.yaml`);
}

/** 登录方式是否按环境分片缓存（含占位符时缓存 ID 带 cacheKey 后缀） */
export function isShardedLoginCache(loginMethodId: string, cacheKey?: string | null): boolean {
  return loginCacheIdFor(loginMethodId, cacheKey) !== `login_${loginMethodId}`;
}

async function readLoginCache(loginCacheId: string, cwd: string): Promise<string | null> {
  try {
    return await fs.readFile(loginCachePath(loginCacheId, cwd), 'utf8');
  } catch {
    return null;
  }
}

/**
 * 把平台下发的登录缓存写到磁盘（目录不存在时创建）。
 * 未下发时不创建也不覆盖文件。分片的登录缓存（按环境区分）平台暂不保存，同样不写。
 * 返回是否写入了文件。
 */
export async function writeLoginCache(
  loginMethodId: string,
  cacheContent: string | undefined | null,
  cwd: string = process.cwd(),
  cacheKey?: string | null,
): Promise<boolean> {
  if (!cacheContent) return false;
  if (isShardedLoginCache(loginMethodId, cacheKey)) return false;
  const file = loginCachePath(loginCacheIdFor(loginMethodId), cwd);
  await fs.mkdir(path.dirname(file), { recursive: true });
  await fs.writeFile(file, cacheContent, 'utf8');
  return true;
}

/** 磁盘内容与下发内容是否不同（都为空视为相同） */
export function loginCacheChanged(
  carried: string | undefined | null,
  onDisk: string | null | undefined,
): boolean {
  return (onDisk ?? '') !== (carried ?? '');
}

/**
 * 登录成功后，磁盘上的登录缓存与下发内容不同时回传平台。
 * 只应在登录阶段成功之后调用：登录失败时磁盘上可能是半成品缓存，不能固化到平台。
 */
export async function uploadLoginCacheIfChanged(args: {
  loginMethodId: string;
  carried: string | undefined | null;
  cwd?: string;
  cacheKey?: string | null;
}): Promise<'uploaded' | 'unchanged' | 'missing' | 'sharded' | 'failed'> {
  const { loginMethodId, carried } = args;
  if (isShardedLoginCache(loginMethodId, args.cacheKey)) {
    logger.info({ loginMethodId, cacheKey: args.cacheKey }, '按环境分片的登录缓存不由平台保存，跳过回传');
    return 'sharded';
  }
  const onDisk = await readLoginCache(loginCacheIdFor(loginMethodId), args.cwd ?? process.cwd());
  if (onDisk === null) return 'missing';
  if (!loginCacheChanged(carried, onDisk)) return 'unchanged';
  const result = await uploadCacheFile(
    'login-caches',
    loginMethodId,
    loginCachePath(loginCacheIdFor(loginMethodId), args.cwd),
  );
  if (result === 'uploaded') {
    logger.info({ loginMethodId }, '登录缓存已回传平台');
  }
  return result;
}
