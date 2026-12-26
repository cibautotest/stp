import { describe, it, expect, beforeEach, afterEach, vi } from 'vitest';
import fs from 'node:fs/promises';
import path from 'node:path';
import { Worker } from '../src/core/worker.js';
import { ApiExchangeProducer } from '../src/observability/kafka.js';

/**
 * Worker 入口行为单测（runner / 录制器 / fetch / Kafka 全部打桩，不启动浏览器）：
 * - 用 params 渲染 nlp 与登录方式字段后传给 runner，并透传 cacheKey；
 * - 录制器收到原始文本（rawNlp）、分片缓存 id 与参数表；
 * - 缓存上传 URL：无 cacheKey 原地址，有 cacheKey 追加 ?cacheKey=。
 */
const CASE_ID = `test-worker-${process.pid}`;
const CACHE_DIR = path.resolve('midscene_run/cache');

function makeWorker() {
  const store = new Map<string, unknown>();
  const worker = new Worker(
    { emit: () => undefined } as never,
    { isCancelled: () => false, remove: () => undefined } as never,
    { get: (id: string) => store.get(id), save: (r: { executionId: string }) => store.set(r.executionId, r) } as never,
    { reportExists: () => false } as never,
  );
  return { worker, store };
}

function task(extra: Record<string, unknown>) {
  return {
    executionId: 'ex-1', caseId: CASE_ID, name: 'c', yamlScript: '', nlp: '输入 ${custName}',
    timeout: 0, headless: true, reportFileName: 'r', executionMode: 'NLP' as const,
    ...extra,
  };
}

let runNlp: ReturnType<typeof vi.spyOn>;
let generateScript: ReturnType<typeof vi.spyOn>;
let fetchMock: ReturnType<typeof vi.fn>;

beforeEach(async () => {
  await fs.mkdir(CACHE_DIR, { recursive: true });
  vi.spyOn(ApiExchangeProducer, 'create').mockResolvedValue(undefined as never);
  fetchMock = vi.fn(async () => new Response('{}', { status: 200 }));
  vi.stubGlobal('fetch', fetchMock);
});
afterEach(async () => {
  await fs.rm(path.join(CACHE_DIR, `${CASE_ID}.cache.yaml`), { force: true });
  await fs.rm(path.join(CACHE_DIR, `${CASE_ID}__env_e1.cache.yaml`), { force: true });
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

async function run(extra: Record<string, unknown>, cacheFile: string) {
  await fs.writeFile(path.join(CACHE_DIR, cacheFile), 'cache: []', 'utf8');
  const { worker, store } = makeWorker();
  store.set('ex-1', { executionId: 'ex-1', status: 'queued' });
  const w = worker as unknown as { runner: { runNlp: (...a: unknown[]) => Promise<unknown> }; codeRecorder: { generateScript: (...a: unknown[]) => Promise<unknown> } };
  runNlp = vi.spyOn(w.runner, 'runNlp').mockResolvedValue({ executionId: 'ex-1', status: 'completed', tasks: [], reportUrl: null });
  generateScript = vi.spyOn(w.codeRecorder, 'generateScript').mockResolvedValue('// script');
  await worker.execute(task(extra) as never);
}

describe('worker placeholder rendering', () => {
  it('下发 params + cacheKey：runner 收到渲染后文本与登录方式字段，录制器收到原始文本 / 分片缓存 id / 参数表', async () => {
    await run({
      cacheKey: 'env_e1',
      params: { custName: '张三', adminUser: 'lisi' },
      loginMethod: { id: 'lm-1', type: 'local', loginUrl: '${adminUser}', username: '${adminUser}', password: 'pw' },
    }, `${CASE_ID}__env_e1.cache.yaml`);

    expect(runNlp).toHaveBeenCalledTimes(1);
    const args = runNlp.mock.calls[0] as unknown[];
    expect(args[2]).toBe('输入 张三');                        // nlp（渲染后）
    expect(args[10]).toMatchObject({ loginUrl: 'lisi', username: 'lisi' }); // loginMethod（渲染后）
    expect(args[12]).toBe('env_e1');                            // cacheKey

    expect(generateScript).toHaveBeenCalledTimes(1);
    const input = generateScript.mock.calls[0][0] as Record<string, unknown>;
    expect(input).toMatchObject({ nlp: '输入 张三', rawNlp: '输入 ${custName}', cacheId: `${CASE_ID}__env_e1`, params: { custName: '张三', adminUser: 'lisi' } });
  });

  it('targetUrl 含占位符：录制器收到原始 targetUrl 用于反向还原', async () => {
    await run({
      targetUrl: 'http://host/${custName}',
      params: { custName: '张三' },
    }, `${CASE_ID}.cache.yaml`);
    expect(runNlp.mock.calls[0][11]).toBe('http://host/张三'); // 导航用渲染后地址
    const input = generateScript.mock.calls[0][0] as Record<string, unknown>;
    expect(input).toMatchObject({ targetUrl: 'http://host/张三', rawTargetUrl: 'http://host/${custName}' });
  });

  it('CODE 模式：录制脚本中的 ${name} 按本次参数值解引用后交给 CodeRunner', async () => {
    await fs.writeFile(path.join(CACHE_DIR, `${CASE_ID}.cache.yaml`), 'cache: []', 'utf8');
    const { worker, store } = makeWorker();
    store.set('ex-1', { executionId: 'ex-1', status: 'queued' });
    const w = worker as unknown as { codeRunner: { run: (...a: unknown[]) => Promise<unknown> } };
    const codeRun = vi.spyOn(w.codeRunner, 'run').mockResolvedValue({ executionId: 'ex-1', status: 'completed', tasks: [], reportUrl: null });
    await worker.execute(task({
      executionMode: 'CODE',
      script: 'async function run(stp) { await stp.fill(stp.page, [], "输入 ${custName}", "${custName}"); }',
      params: { custName: '张三' },
    }) as never);
    const script = codeRun.mock.calls[0][3] as string;
    expect(script).toContain('"输入 张三", "张三"');
    expect(script).not.toContain('${custName}');
  });

  it('未下发 params：runner 收到原文，cacheKey 为 undefined，上传 URL 不带 cacheKey', async () => {
    await run({}, `${CASE_ID}.cache.yaml`);
    const args = runNlp.mock.calls[0] as unknown[];
    expect(args[2]).toBe('输入 ${custName}');
    expect(args[12]).toBeUndefined();

    const put = cachePutUrl();
    expect(put!.endsWith(`/internal/caches/${CASE_ID}`)).toBe(true);
    expect(put).not.toContain('cacheKey');
  });

  it('分片缓存上传：读 caseId__{cacheKey} 文件，URL 追加 ?cacheKey=', async () => {
    await fs.rm(path.join(CACHE_DIR, `${CASE_ID}.cache.yaml`), { force: true });
    await run({ cacheKey: 'env_e1', params: { custName: '张三' } }, `${CASE_ID}__env_e1.cache.yaml`);
    const put = cachePutUrl();
    expect(put!.endsWith(`/internal/caches/${CASE_ID}?cacheKey=env_e1`)).toBe(true);
  });

  it('缓存上传失败只告警不抛出', async () => {
    fetchMock.mockImplementation(async (url: string) => (String(url).includes('/internal/caches/')
      ? new Response('err', { status: 500 })
      : new Response('{}', { status: 200 })));
    await run({ cacheKey: 'env_e1', params: { custName: '张三' } }, `${CASE_ID}__env_e1.cache.yaml`);
    expect(generateScript).toHaveBeenCalledTimes(1); // 走到这里说明上传失败未抛出
    // 上传失败时保留本地缓存文件，避免缓存丢失
    await expect(fs.stat(path.join(CACHE_DIR, `${CASE_ID}__env_e1.cache.yaml`))).resolves.toBeDefined();
  });

  it('缓存上传成功后删除执行机本地缓存文件', async () => {
    await run({ cacheKey: 'env_e1', params: { custName: '张三' } }, `${CASE_ID}__env_e1.cache.yaml`);
    await expect(fs.stat(path.join(CACHE_DIR, `${CASE_ID}__env_e1.cache.yaml`))).rejects.toBeDefined();
  });

  it('录制器生成脚本先于删除本地缓存文件', async () => {
    await fs.writeFile(path.join(CACHE_DIR, `${CASE_ID}.cache.yaml`), 'cache: []', 'utf8');
    const { worker, store } = makeWorker();
    store.set('ex-1', { executionId: 'ex-1', status: 'queued' });
    const w = worker as unknown as {
      runner: { runNlp: (...a: unknown[]) => Promise<unknown> };
      codeRecorder: { generateScript: (...a: unknown[]) => Promise<unknown> };
    };
    vi.spyOn(w.runner, 'runNlp').mockResolvedValue({ executionId: 'ex-1', status: 'completed', tasks: [], reportUrl: null });
    let cacheVisibleDuringRecording = false;
    vi.spyOn(w.codeRecorder, 'generateScript').mockImplementation(async () => {
      await fs.access(path.join(CACHE_DIR, `${CASE_ID}.cache.yaml`));
      cacheVisibleDuringRecording = true;
      return '// script';
    });
    await worker.execute(task({}) as never);
    expect(cacheVisibleDuringRecording).toBe(true);
    await expect(fs.stat(path.join(CACHE_DIR, `${CASE_ID}.cache.yaml`))).rejects.toBeDefined();
  });

  function cachePutUrl(): string | undefined {
    return fetchMock.mock.calls.map((c) => String(c[0])).find((u) => u.includes('/internal/caches/'));
  }
});
