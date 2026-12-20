import { describe, it, expect, beforeEach, afterEach } from 'vitest';
import fs from 'node:fs/promises';
import os from 'node:os';
import path from 'node:path';
import { runJob, clearDownloadsDir, toQueueTask } from '../src/job/runner.js';
import type { JobFile } from '../src/job/schema.js';
import { ExecutionStore } from '../src/store/execution-store.js';
import { BatchReportMerger } from '../src/reports/merge.js';

/**
 * 作业运行器：items[] → QueueTask 映射、下载目录清空、退出码判定。
 */
const CONFIG = { EXECUTION_TIMEOUT_MS: 120_000, BROWSER_HEADLESS: true, OBSERVABILITY_ENABLED: false };

function job(extra: Partial<JobFile> = {}): JobFile {
  return {
    jobId: 'job-1',
    items: [
      { executionId: 'ex-1', id: 'case-1', name: '用例一', nlp: '打开首页' },
      { executionId: 'ex-2', id: 'case-2', name: '用例二', nlp: '打开列表', timeout: 5000, headless: false },
    ],
    ...extra,
  };
}

let tmp: string;
beforeEach(async () => {
  tmp = await fs.mkdtemp(path.join(os.tmpdir(), 'stp-job-'));
});
afterEach(async () => {
  await fs.rm(tmp, { recursive: true, force: true });
});

describe('toQueueTask', () => {
  it('使用平台预生成的 executionId，缺省值与 HTTP 异步执行一致', () => {
    const task = toQueueTask(job().items[0], CONFIG);
    expect(task.executionId).toBe('ex-1');
    expect(task.caseId).toBe('case-1');
    expect(task.timeout).toBe(120_000);
    expect(task.headless).toBe(true);
    expect(task.executionMode).toBe('NLP');
    expect(task.reportFileName).toMatch(/^用例一-\d{14}$/);
  });

  it('显式字段优先于缺省值', () => {
    const task = toQueueTask(job().items[1], CONFIG);
    expect(task.timeout).toBe(5000);
    expect(task.headless).toBe(false);
  });
});

describe('clearDownloadsDir', () => {
  it('清空下载目录内容并保留目录本身', async () => {
    const dir = path.join(tmp, 'midscene_run', 'downloads');
    await fs.mkdir(dir, { recursive: true });
    await fs.writeFile(path.join(dir, 'a.txt'), 'x', 'utf8');
    await fs.mkdir(path.join(dir, 'sub'), { recursive: true });

    await clearDownloadsDir(tmp);

    expect(await fs.readdir(dir)).toEqual([]);
  });

  it('目录不存在时创建空目录', async () => {
    await clearDownloadsDir(tmp);
    const dir = path.join(tmp, 'midscene_run', 'downloads');
    expect(await fs.readdir(dir)).toEqual([]);
  });
});

describe('runJob', () => {
  it('按顺序串行执行，每条用例前清空下载目录，并先创建执行记录', async () => {
    const calls: string[] = [];
    const downloadsDir = path.join(tmp, 'midscene_run', 'downloads');
    const store = new ExecutionStore();

    const code = await runJob(job(), {
      store,
      config: CONFIG,
      cwd: tmp,
      execute: async (task) => {
        const record = store.get(task.executionId);
        calls.push(`${task.executionId}:${record?.status}`);
        await fs.writeFile(path.join(downloadsDir, `${task.executionId}.bin`), 'x', 'utf8');
      },
    });

    expect(calls).toEqual(['ex-1:queued', 'ex-2:queued']);
    expect(await fs.readdir(downloadsDir)).toEqual(['ex-2.bin']);
    expect(code).toBe(0);
  });

  it('executionConcurrency=PARALLEL 时并行执行作业内用例', async () => {
    let active = 0;
    let maxActive = 0;
    const code = await runJob(job({ executionConcurrency: 'PARALLEL' }), {
      store: new ExecutionStore(),
      config: CONFIG,
      cwd: tmp,
      execute: async () => {
        active++;
        maxActive = Math.max(maxActive, active);
        await new Promise(resolve => setTimeout(resolve, 30));
        active--;
      },
    });
    expect(code).toBe(0);
    expect(maxActive).toBe(2);
  });

  it('单条用例意外抛错不中断后续，退出码为 2', async () => {
    const executed: string[] = [];

    const code = await runJob(job(), {
      store: new ExecutionStore(),
      config: CONFIG,
      cwd: tmp,
      execute: async (task) => {
        executed.push(task.executionId);
        if (task.executionId === 'ex-1') throw new Error('boom');
      },
    });

    expect(executed).toEqual(['ex-1', 'ex-2']);
    expect(code).toBe(2);
  });

  it('配置了 merge 时传入 executionId → 报告文件名映射与平台指定的报告 ID', async () => {
    const requests: unknown[] = [];
    const executed: string[] = [];

    const code = await runJob(job({ merge: { reportId: 'batch-9', batchName: '计划' } }), {
      store: new ExecutionStore(),
      config: CONFIG,
      cwd: tmp,
      execute: async (task) => { executed.push(task.executionId); },
      mergeReports: async (request) => {
        requests.push(request);
        return { success: true, mergedReportPath: 'batch-9', mergedReportUrl: 'http://x/batch-9' };
      },
    });

    expect(code).toBe(0);
    expect(requests).toHaveLength(1);
    const request = requests[0] as { executionIds: string[]; reportFileNames: Record<string, string>; reportId?: string; batchName?: string };
    expect(request.executionIds).toEqual(['ex-1', 'ex-2']);
    expect(Object.keys(request.reportFileNames).sort()).toEqual(['ex-1', 'ex-2']);
    expect(request.reportFileNames['ex-1']).toMatch(/^用例一-\d{14}$/);
    expect(request.reportId).toBe('batch-9');
    expect(request.batchName).toBe('计划');
    expect(executed).toEqual(['ex-1', 'ex-2']);
  });

  it('merge 失败时退出码为 2；未配置 merge 时不调用合并', async () => {
    let mergeCalls = 0;
    const base = { store: new ExecutionStore(), config: CONFIG, cwd: tmp, execute: async () => undefined };

    const ok = await runJob(job(), { ...base, mergeReports: async () => { mergeCalls++; return { success: true, mergedReportPath: null, mergedReportUrl: null }; } });
    expect(ok).toBe(0);
    expect(mergeCalls).toBe(0);

    const failed = await runJob(job({ merge: { reportId: 'batch-1' } }), { ...base, mergeReports: async () => { mergeCalls++; return { success: false, mergedReportPath: null, mergedReportUrl: null, error: 'x' }; } });
    expect(failed).toBe(2);
    expect(mergeCalls).toBe(1);
  });
});

describe('BatchReportMerger 文件名映射', () => {
  it('传入映射时按映射查找报告文件；不传时仍按 executionId 查找', async () => {
    const looked: string[] = [];
    const reportManager = { getReportPath: (name: string) => { looked.push(name); return null; } } as never;

    const merger = new BatchReportMerger(reportManager, new ExecutionStore());
    await merger.mergeReports({ executionIds: ['ex-1', 'ex-2'], reportFileNames: { 'ex-1': '用例一-20261101120000' } });
    expect(looked).toEqual(['用例一-20261101120000', 'ex-2']);

    looked.length = 0;
    await merger.mergeReports({ executionIds: ['ex-1'] });
    expect(looked).toEqual(['ex-1']);
  });
});
