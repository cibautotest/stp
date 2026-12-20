import { describe, expect, it } from 'vitest';
import { BatchReportMerger } from '../src/reports/merge.js';
import type { ExecutionRecord } from '../src/models/execution.js';

function fakeReportManager(knownFiles: Record<string, string>) {
  const asked: string[] = [];
  return {
    asked,
    async getReportPath(name: string) {
      asked.push(name);
      return knownFiles[name] ?? null;
    },
    async uploadReportFile() {
      return '/api/platform/reports/content/batch-x';
    },
  };
}

function record(executionId: string, reportFileName?: string): ExecutionRecord {
  return {
    executionId,
    input: { id: 'case-1', name: '用例一' },
    yamlScript: '',
    status: 'completed',
    progress: 0,
    startedAt: null,
    completedAt: null,
    duration: 1000,
    reportUrl: null,
    error: null,
    result: null,
    queuePosition: -1,
    reportFileName,
  };
}

describe('BatchReportMerger 报告文件定位', () => {
  it('HTTP 模式未传 reportFileNames 时，按执行记录上的写盘文件名查找报告', async () => {
    const manager = fakeReportManager({ '用例一-20261214140000': '/tmp/用例一-20261214140000.html' });
    const store = { get: (id: string) => (id === 'exec-1' ? record('exec-1', '用例一-20261214140000') : undefined) };
    const merger = new BatchReportMerger(manager as never, store as never);

    const appendCalls: unknown[] = [];
    const tool = (await import('@midscene/core')).ReportMergingTool.prototype;
    const originalAppend = tool.append;
    const originalMerge = tool.mergeReports;
    tool.append = function (this: unknown, item: unknown) { appendCalls.push(item); };
    tool.mergeReports = () => '/tmp/batch-x.html';
    try {
      const result = await merger.mergeReports({ executionIds: ['exec-1'], batchName: 'batch-x' });
      expect(result.success).toBe(true);
      expect(manager.asked).toEqual(['用例一-20261214140000']);
      expect(appendCalls).toHaveLength(1);
    } finally {
      tool.append = originalAppend;
      tool.mergeReports = originalMerge;
    }
  });

  it('显式传入的 reportFileNames 优先于执行记录', async () => {
    const manager = fakeReportManager({ explicit: '/tmp/explicit.html' });
    const store = { get: () => record('exec-1', '用例一-20261214140000') };
    const merger = new BatchReportMerger(manager as never, store as never);
    const tool = (await import('@midscene/core')).ReportMergingTool.prototype;
    const originalAppend = tool.append;
    const originalMerge = tool.mergeReports;
    tool.append = function () {};
    tool.mergeReports = () => '/tmp/batch-x.html';
    try {
      await merger.mergeReports({ executionIds: ['exec-1'], batchName: 'batch-x', reportFileNames: { 'exec-1': 'explicit' } });
      expect(manager.asked).toEqual(['explicit']);
    } finally {
      tool.append = originalAppend;
      tool.mergeReports = originalMerge;
    }
  });
});
