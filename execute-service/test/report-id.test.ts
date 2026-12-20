import { describe, expect, it } from 'vitest';
import { toQueueTask } from '../src/core/execution-record.js';
import { parseJobFile } from '../src/job/schema.js';
import { executeSyncBodySchema } from '../src/api/openapi-schemas.js';

const config = { EXECUTION_TIMEOUT_MS: 60000, BROWSER_HEADLESS: true, OBSERVABILITY_ENABLED: false };

describe('reportId 透传', () => {
  it('用例输入 → 队列任务保留 reportId', () => {
    const task = toQueueTask('exec-1', { id: 'case-1', name: '用例', nlp: '打开页面', reportId: '42' }, config);
    expect(task.reportId).toBe('42');
  });

  it('作业文件校验接受 reportId，并保留在作业项中', () => {
    const parsed = parseJobFile({
      jobId: 'job-1',
      items: [{ executionId: 'exec-1', id: 'case-1', name: '用例', nlp: '打开页面', reportId: '42' }],
    });
    expect(parsed.ok).toBe(true);
    if (parsed.ok) {
      expect(parsed.data.items[0].reportId).toBe('42');
    }
  });

  it('串行分组键与执行顺序透传到队列任务，作业文件接受执行顺序', () => {
    const task = toQueueTask(
      'exec-1',
      { id: 'case-1', name: '用例', nlp: '打开页面', executionConcurrency: 'SERIAL', serialGroupKey: 'batch-1' },
      config,
    );
    expect(task.executionConcurrency).toBe('SERIAL');
    expect(task.serialGroupKey).toBe('batch-1');

    const parsed = parseJobFile({
      jobId: 'job-1',
      executionConcurrency: 'PARALLEL',
      items: [{ executionId: 'exec-1', id: 'case-1', name: '用例', nlp: '打开页面', executionConcurrency: 'PARALLEL' }],
    });
    expect(parsed.ok).toBe(true);
    if (parsed.ok) {
      expect(parsed.data.executionConcurrency).toBe('PARALLEL');
      expect(parsed.data.items[0].executionConcurrency).toBe('PARALLEL');
    }
  });

  it('Fastify 请求体 JSON Schema 声明 reportId / 执行顺序 / 串行分组键，避免被 additionalProperties 过滤', () => {
    const props = executeSyncBodySchema.properties as Record<string, unknown>;
    expect(props.reportId).toBeDefined();
    expect(props.executionConcurrency).toBeDefined();
    expect(props.serialGroupKey).toBeDefined();
  });
});
