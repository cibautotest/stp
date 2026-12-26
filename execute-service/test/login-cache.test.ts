import { describe, it, expect, beforeEach, afterEach, vi } from 'vitest';
import fs from 'node:fs/promises';
import os from 'node:os';
import path from 'node:path';
import {
  loginCachePath,
  writeLoginCache,
  loginCacheChanged,
  uploadLoginCacheIfChanged,
} from '../src/core/login-cache.js';
import { cacheUploadUrl, uploadCacheFile, removeCacheFileIfExists } from '../src/core/cache-upload.js';

/**
 * 登录缓存由平台下发并在登录成功后回传：
 * - 落盘：下发才写，未下发不动文件；分片缓存不由平台保存；
 * - 回传：首次生成 / 命中未变 / 未下发且无文件 / 分片跳过；
 * - 共享回传函数：URL 拼接、缺文件不请求、失败只告警不抛出。
 */
let tmp: string;
let fetchMock: ReturnType<typeof vi.fn>;

// 平台地址与回传令牌在配置模块加载时读取并缓存，改环境变量不生效，这里直接替换取配置的函数
vi.mock('../src/config.js', async (importOriginal) => {
  const actual = await importOriginal<typeof import('../src/config.js')>();
  return {
    ...actual,
    getConfig: () => ({
      ...actual.getConfig(),
      PLATFORM_REPORT_UPLOAD_URL: 'http://platform.test/api/platform/internal/reports',
      REPORT_UPLOAD_TOKEN: 'token-1234567890abcdefghijklmnopqrst',
    }),
  };
});

beforeEach(async () => {
  tmp = await fs.mkdtemp(path.join(os.tmpdir(), 'stp-login-cache-'));
  fetchMock = vi.fn(async () => new Response('{"success":true}', { status: 200 }));
  vi.stubGlobal('fetch', fetchMock);
});
afterEach(async () => {
  await fs.rm(tmp, { recursive: true, force: true });
  vi.unstubAllGlobals();
});

const cacheFile = () => path.join(tmp, 'midscene_run', 'cache', 'login_lm-1.cache.yaml');

describe('登录缓存落盘', () => {
  it('下发了缓存内容：登录阶段前写入 login_{id}.cache.yaml，内容一致', async () => {
    const written = await writeLoginCache('lm-1', 'cache: []', tmp);
    expect(written).toBe(true);
    expect(await fs.readFile(cacheFile(), 'utf8')).toBe('cache: []');
  });

  it('未下发缓存：不创建也不覆盖已有文件', async () => {
    expect(await writeLoginCache('lm-1', undefined, tmp)).toBe(false);
    await expect(fs.stat(cacheFile())).rejects.toBeDefined();

    await fs.mkdir(path.dirname(cacheFile()), { recursive: true });
    await fs.writeFile(cacheFile(), 'old', 'utf8');
    expect(await writeLoginCache('lm-1', null, tmp)).toBe(false);
    expect(await fs.readFile(cacheFile(), 'utf8')).toBe('old');
  });

  it('按环境分片的登录缓存：平台只保存单一内容，分片时不写入', async () => {
    expect(await writeLoginCache('lm-1', 'cache: []', tmp, 'env_e1')).toBe(false);
    await expect(fs.stat(cacheFile())).rejects.toBeDefined();
  });

  it('缓存文件路径固定在 midscene_run/cache 下', () => {
    expect(loginCachePath('login_lm-1', tmp)).toBe(cacheFile());
  });
});

describe('登录缓存是否变化', () => {
  it('内容相同或都为空 → 不变；否则 → 变化', () => {
    expect(loginCacheChanged('a', 'a')).toBe(false);
    expect(loginCacheChanged(undefined, null)).toBe(false);
    expect(loginCacheChanged('', '')).toBe(false);
    expect(loginCacheChanged(undefined, 'generated')).toBe(true);
    expect(loginCacheChanged('old', 'new')).toBe(true);
    expect(loginCacheChanged('old', null)).toBe(true);
  });
});

describe('登录成功后回传登录缓存', () => {
  async function putCache(content: string) {
    await fs.mkdir(path.dirname(cacheFile()), { recursive: true });
    await fs.writeFile(cacheFile(), content, 'utf8');
  }

  it('首次登录生成缓存（未下发、磁盘有内容）→ 回传到 /internal/login-caches/{id}', async () => {
    await putCache('generated');
    const result = await uploadLoginCacheIfChanged({ loginMethodId: 'lm-1', carried: undefined, cwd: tmp });
    expect(result).toBe('uploaded');
    expect(fetchMock).toHaveBeenCalledTimes(1);
    const [url, init] = fetchMock.mock.calls[0] as [string, RequestInit];
    expect(url).toBe('http://platform.test/api/platform/internal/login-caches/lm-1');
    expect(init.method).toBe('PUT');
    expect((init.headers as Record<string, string>)['x-report-upload-token']).toBe('token-1234567890abcdefghijklmnopqrst');
    expect(Buffer.from(init.body as Buffer).toString('utf8')).toBe('generated');
  });

  it('命中缓存且内容未变 → 不回传', async () => {
    await putCache('same');
    const result = await uploadLoginCacheIfChanged({ loginMethodId: 'lm-1', carried: 'same', cwd: tmp });
    expect(result).toBe('unchanged');
    expect(fetchMock).not.toHaveBeenCalled();
  });

  it('未下发且磁盘没有缓存文件 → 不请求', async () => {
    const result = await uploadLoginCacheIfChanged({ loginMethodId: 'lm-1', carried: undefined, cwd: tmp });
    expect(result).toBe('missing');
    expect(fetchMock).not.toHaveBeenCalled();
  });

  it('分片登录缓存 → 跳过回传', async () => {
    await putCache('sharded');
    const result = await uploadLoginCacheIfChanged({ loginMethodId: 'lm-1', carried: undefined, cwd: tmp, cacheKey: 'env_e1' });
    expect(result).toBe('sharded');
    expect(fetchMock).not.toHaveBeenCalled();
  });

  it('平台回传接口不可用 → 不向上抛出', async () => {
    await putCache('generated');
    fetchMock.mockResolvedValueOnce(new Response('not found', { status: 404 }));
    await expect(uploadLoginCacheIfChanged({ loginMethodId: 'lm-1', carried: undefined, cwd: tmp })).resolves.toBe('failed');
    fetchMock.mockRejectedValueOnce(new Error('connection refused'));
    await expect(uploadLoginCacheIfChanged({ loginMethodId: 'lm-1', carried: undefined, cwd: tmp })).resolves.toBe('failed');
  });
});

describe('共享的缓存回传函数', () => {
  it('用例缓存地址：无 cacheKey 为原地址，有 cacheKey 追加 ?cacheKey=', () => {
    expect(cacheUploadUrl('caches', 'case-1')).toBe('http://platform.test/api/platform/internal/caches/case-1');
    expect(cacheUploadUrl('caches', 'case-1', 'env e1')).toBe('http://platform.test/api/platform/internal/caches/case-1?cacheKey=env%20e1');
  });

  it('缓存文件不存在：不发请求', async () => {
    expect(await uploadCacheFile('caches', 'case-1', path.join(tmp, 'none.cache.yaml'))).toBe('missing');
    expect(fetchMock).not.toHaveBeenCalled();
  });

  it('请求失败只告警不抛出', async () => {
    const file = path.join(tmp, 'case-1.cache.yaml');
    await fs.writeFile(file, 'cache', 'utf8');
    fetchMock.mockRejectedValueOnce(new Error('boom'));
    expect(await uploadCacheFile('caches', 'case-1', file)).toBe('failed');
  });

  it('清理本地缓存文件：存在则删除，不存在不抛错', async () => {
    const file = path.join(tmp, 'case-1.cache.yaml');
    await fs.writeFile(file, 'cache', 'utf8');
    expect(await removeCacheFileIfExists(file)).toBe(true);
    await expect(fs.stat(file)).rejects.toBeDefined();
    expect(await removeCacheFileIfExists(file)).toBe(false);
  });
});
