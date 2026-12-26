import { describe, it, expect } from 'vitest';
import { parseJobFile } from '../src/job/schema.js';

/**
 * 作业文件校验：jobId + items[]（复用 /execute/async 请求体校验并叠加 executionId）+ 可选 merge。
 */
describe('job file schema', () => {
  const valid = {
    jobId: 'job-001',
    items: [{ executionId: 'ex-001', id: 'case-1', name: '用例一', nlp: '打开首页' }],
  };

  it('合法作业文件通过校验，并保留 merge', () => {
    const parsed = parseJobFile({ ...valid, merge: { reportId: 'batch-7', batchName: '计划A' } });
    expect(parsed.ok).toBe(true);
    if (parsed.ok) {
      expect(parsed.data.jobId).toBe('job-001');
      expect(parsed.data.items).toHaveLength(1);
      expect(parsed.data.merge?.reportId).toBe('batch-7');
    }
  });

  it('缺少 jobId 被拒绝', () => {
    const parsed = parseJobFile({ items: valid.items });
    expect(parsed.ok).toBe(false);
  });

  it('items 为空被拒绝', () => {
    const parsed = parseJobFile({ ...valid, items: [] });
    expect(parsed.ok).toBe(false);
  });

  it('executionId 含非法字符被拒绝', () => {
    const parsed = parseJobFile({ ...valid, items: [{ ...valid.items[0], executionId: 'a/b..c' }] });
    expect(parsed.ok).toBe(false);
  });

  it('item 缺少 nlp 被拒绝（沿用 /execute/async 的校验）', () => {
    const parsed = parseJobFile({ ...valid, items: [{ executionId: 'ex-001', id: 'case-1', name: 'x', nlp: '' }] });
    expect(parsed.ok).toBe(false);
  });

  it('平台序列化的 null 字段按缺省处理', () => {
    const parsed = parseJobFile({
      ...valid,
      merge: null,
      items: [{ ...valid.items[0], timeout: null, headless: null, params: null }],
    });
    expect(parsed.ok).toBe(true);
  });

  it('平台附加的 hostMapping / extraHosts 字段被忽略而不是拒绝（zod 默认剥离未知字段）', () => {
    const parsed = parseJobFile({
      ...valid,
      extraHosts: ['test.example.com:10.1.2.3'],
      items: [{ ...valid.items[0], hostMapping: { 'test.example.com': '10.1.2.3' } }],
    });
    expect(parsed.ok).toBe(true);
    if (parsed.ok) {
      expect(parsed.data.items[0]).not.toHaveProperty('hostMapping');
    }
  });
});
