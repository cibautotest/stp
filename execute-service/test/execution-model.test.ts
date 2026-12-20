import { describe, it, expect, beforeEach, afterEach, vi } from 'vitest';
import { applyExecutionModel } from '../src/core/execution-model.js';

/**
 * 平台下发的执行模型 → MIDSCENE_MODEL_* 环境变量：
 * 四项齐全时全部写入；缺项恢复为执行端自身配置；未下发时全部恢复为执行端自身配置
 * （而不是沿用上一次下发写入的值）。
 */
const KEYS = ['MIDSCENE_MODEL_BASE_URL', 'MIDSCENE_MODEL_API_KEY', 'MIDSCENE_MODEL_NAME', 'MIDSCENE_MODEL_FAMILY'] as const;

beforeEach(() => {
  // 每个用例开始前都处于"执行端自身配置"：模块在首次调用时记录这份配置
  for (const key of KEYS) process.env[key] = 'own-value';
});
afterEach(() => {
  for (const key of KEYS) process.env[key] = 'own-value';
});

describe('applyExecutionModel', () => {
  it('首次调用：下发了四项 → 四个环境变量都等于下发值', () => {
    const written = applyExecutionModel({
      baseUrl: 'https://exec.example.com/v1', apiKey: 'sk-exec', modelName: 'qwen3-vl-plus', modelFamily: 'qwen3-vl',
    });
    expect(written).toEqual([...KEYS]);
    expect(process.env.MIDSCENE_MODEL_BASE_URL).toBe('https://exec.example.com/v1');
    expect(process.env.MIDSCENE_MODEL_API_KEY).toBe('sk-exec');
    expect(process.env.MIDSCENE_MODEL_NAME).toBe('qwen3-vl-plus');
    expect(process.env.MIDSCENE_MODEL_FAMILY).toBe('qwen3-vl');
  });

  it('下发了但缺字段（null / 空串 / 未传）→ 对应变量恢复为执行端自身配置，其余照常写入', () => {
    const written = applyExecutionModel({ baseUrl: null, apiKey: '  ', modelName: 'qwen3-vl-plus', modelFamily: undefined });
    expect(written).toEqual(['MIDSCENE_MODEL_NAME']);
    expect(process.env.MIDSCENE_MODEL_BASE_URL).toBe('own-value');
    expect(process.env.MIDSCENE_MODEL_API_KEY).toBe('own-value');
    expect(process.env.MIDSCENE_MODEL_NAME).toBe('qwen3-vl-plus');
    expect(process.env.MIDSCENE_MODEL_FAMILY).toBe('own-value');
  });

  it('未下发（null / undefined）→ 四个变量都恢复为执行端自身配置，不沿用上一次下发的值', () => {
    applyExecutionModel({ baseUrl: 'https://exec.example.com/v1', apiKey: 'sk-exec', modelName: 'qwen3-vl-plus', modelFamily: 'qwen3-vl' });
    expect(applyExecutionModel(null)).toEqual([]);
    for (const key of KEYS) expect(process.env[key]).toBe('own-value');

    applyExecutionModel({ modelName: 'other-model' } as never);
    expect(applyExecutionModel(undefined)).toEqual([]);
    for (const key of KEYS) expect(process.env[key]).toBe('own-value');
  });

  it('执行端自身没有配置某个变量：未下发时该变量保持不存在', async () => {
    vi.resetModules();
    delete process.env.MIDSCENE_MODEL_FAMILY;
    const fresh = await import('../src/core/execution-model.js');
    fresh.applyExecutionModel({ modelName: 'qwen3-vl-plus', modelFamily: 'qwen3-vl' } as never);
    expect(process.env.MIDSCENE_MODEL_FAMILY).toBe('qwen3-vl');
    fresh.applyExecutionModel(null);
    expect(process.env.MIDSCENE_MODEL_FAMILY).toBeUndefined();
  });

  it('队列任务映射：executionModel 从用例输入带到队列任务', async () => {
    const { toQueueTask } = await import('../src/core/execution-record.js');
    const model = { baseUrl: 'https://exec.example.com/v1', apiKey: 'sk-exec', modelName: 'qwen3-vl-plus', modelFamily: 'qwen3-vl' };
    const task = toQueueTask('ex-1', { id: 'c1', name: '用例', nlp: '打开首页', executionModel: model },
      { EXECUTION_TIMEOUT_MS: 1000, BROWSER_HEADLESS: true, OBSERVABILITY_ENABLED: false });
    expect(task.executionModel).toEqual(model);
    const plain = toQueueTask('ex-2', { id: 'c1', name: '用例', nlp: '打开首页' },
      { EXECUTION_TIMEOUT_MS: 1000, BROWSER_HEADLESS: true, OBSERVABILITY_ENABLED: false });
    expect(plain.executionModel).toBeUndefined();
  });
});
