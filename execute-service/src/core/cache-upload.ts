import fs from 'node:fs/promises';
import path from 'node:path';
import { getConfig } from '../config.js';
import { logger } from '../utils/logger.js';

/** 缓存回传的内部接口类别：用例缓存 / 登录缓存 */
export type CacheUploadKind = 'caches' | 'login-caches';

/** 缓存回传结果：成功 / 本地无文件 / 请求失败（失败只告警，不抛出） */
export type CacheUploadResult = 'uploaded' | 'missing' | 'failed';

/**
 * 把"报告上传地址"（…/internal/reports）换成缓存回传地址：
 * …/internal/caches/{id}[?cacheKey=…] 或 …/internal/login-caches/{id}
 */
export function cacheUploadUrl(kind: CacheUploadKind, id: string, cacheKey?: string): string {
  const base = getConfig()
    .PLATFORM_REPORT_UPLOAD_URL.replace(/\/internal\/reports$/, `/internal/${kind}`);
  const url = `${base}/${encodeURIComponent(id)}`;
  return cacheKey ? `${url}?cacheKey=${encodeURIComponent(cacheKey)}` : url;
}

/**
 * 把磁盘上的缓存文件回传到平台（请求头带 X-Report-Upload-Token）。
 * 文件不存在时不请求；请求失败只记录告警，不向上抛出——回传是执行的收尾动作，不影响执行结果。
 */
export async function uploadCacheFile(
  kind: CacheUploadKind,
  id: string,
  file: string,
  cacheKey?: string,
): Promise<CacheUploadResult> {
  let content: Buffer;
  try {
    content = await fs.readFile(file);
  } catch {
    return 'missing';
  }
  try {
    const response = await fetch(cacheUploadUrl(kind, id, cacheKey), {
      method: 'PUT',
      headers: {
        'content-type': 'text/plain; charset=utf-8',
        'x-report-upload-token': getConfig().REPORT_UPLOAD_TOKEN,
      },
      body: new Uint8Array(content),
    });
    if (!response.ok) throw new Error(`cache upload HTTP ${response.status}`);
  } catch (err) {
    logger.warn({ kind, id, cacheKey, err }, 'cache upload failed');
    return 'failed';
  }
  return 'uploaded';
}

/**
 * 上传成功后删除本地缓存文件，避免平台删除缓存后仍被本地旧文件命中。
 * 文件不存在视为已清理；删除失败只告警，不向上抛出。
 */
export async function removeCacheFileIfExists(file: string): Promise<boolean> {
  try {
    await fs.unlink(file);
    return true;
  } catch (err) {
    if ((err as NodeJS.ErrnoException)?.code !== 'ENOENT') {
      logger.warn({ file, err }, 'cache file cleanup failed');
    }
    return false;
  }
}
