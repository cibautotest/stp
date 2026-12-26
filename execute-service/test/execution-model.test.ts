import { describe, it, expect, beforeEach, afterEach, vi } from 'vitest';
import { applyExecutionModel } from '../src/core/execution-model.js';

/**
 * 平台下发的执行模型 → Midscene 模型环境变量：
 * - 视觉识别模型（vision*）→ 默认槽位 MIDSCENE_MODEL_*（Midscene Locate 视觉定位使用默认槽位）+ MIDSCENE_INSIGHT_MODEL_*（aiQuery/aiAssert/aiWaitFor）；
 * - 执行规划模型（基础四项）→ MIDSCENE_PLANNING_MODEL_*（planning 槽位），只负责任务规划；
 * - 视觉模型未配置时默认槽位使用基础四项、insight 恢复执行端自身配置；
 * - 缺字段 / 未下发时恢复为执行端自身配置，不沿用上一次执行写入的值。
 */
const DEFAULT_KEYS = [
  'MIDSCENE_MODEL_BASE_URL', 'MIDSCENE_MODEL_API_KEY', 'MIDSCENE_MODEL_NAME', 'MIDSCENE_MODEL_FAMILY',
] as const;
const PLANNING_KEYS = [
  'MIDSCENE_PLANNING_MODEL_BASE_URL', 'MIDSCENE_PLANNING_MODEL_API_KEY',
  'MIDSCENE_PLANNING_MODEL_NAME', 'MIDSCENE_PLANNING_MODEL_FAMILY',
] as const;
const VISION_KEYS = [
  'MIDSCENE_INSIGHT_MODEL_BASE_URL', 'MIDSCENE_INSIGHT_MODEL_API_KEY',
  'MIDSCENE_INSIGHT_MODEL_NAME', 'MIDSCENE_INSIGHT_MODEL_FAMILY',
] as const;
const ALL_KEYS = [...DEFAULT_KEYS, ...PLANNING_KEYS, ...VISION_KEYS];

const planningModel = {
  baseUrl: 'https://exec.example.com/v1',
  apiKey: 'sk-exec',
  modelName: 'qwen3-vl-plus',
  modelFamily: 'qwen3-vl',
};

const visionModel = {
  visionBaseUrl: 'https://vision.example.com/v1',
  visionApiKey: 'sk-vision',
  visionModelName: 'qwen-vl-max',
  visionModelFamily: 'qwen-vl',
};

beforeEach(() => {
  // 每个用例开始前都处于"执行端自身配置"：模块在首次调用时记录这份配置
  for (const key of ALL_KEYS) process.env[key] = 'own-value';
});
afterEach(() => {
  for (const key of ALL_KEYS) process.env[key] = 'own-value';
});

describe('applyExecutionModel', () => {
  it('只下发执行规划模型：默认槽位与 planning 槽位都写入，视觉模型槽位恢复自身配置', () => {
    const written = applyExecutionModel(planningModel);
    expect(written).toEqual([...DEFAULT_KEYS, ...PLANNING_KEYS]);
    expect(process.env.MIDSCENE_MODEL_BASE_URL).toBe('https://exec.example.com/v1');
    expect(process.env.MIDSCENE_MODEL_API_KEY).toBe('sk-exec');
    expect(process.env.MIDSCENE_MODEL_NAME).toBe('qwen3-vl-plus');
    expect(process.env.MIDSCENE_MODEL_FAMILY).toBe('qwen3-vl');
    expect(process.env.MIDSCENE_PLANNING_MODEL_BASE_URL).toBe('https://exec.example.com/v1');
    expect(process.env.MIDSCENE_PLANNING_MODEL_API_KEY).toBe('sk-exec');
    expect(process.env.MIDSCENE_PLANNING_MODEL_NAME).toBe('qwen3-vl-plus');
    expect(process.env.MIDSCENE_PLANNING_MODEL_FAMILY).toBe('qwen3-vl');
    for (const key of VISION_KEYS) expect(process.env[key]).toBe('own-value');
  });

  it('同时下发规划模型与视觉模型：默认槽位与 insight 槽位用视觉模型（视觉定位走视觉模型），planning 槽位用规划模型', () => {
    const written = applyExecutionModel({ ...planningModel, ...visionModel });
    expect(written).toEqual([...DEFAULT_KEYS, ...PLANNING_KEYS, ...VISION_KEYS]);
    expect(process.env.MIDSCENE_MODEL_BASE_URL).toBe('https://vision.example.com/v1');
    expect(process.env.MIDSCENE_MODEL_API_KEY).toBe('sk-vision');
    expect(process.env.MIDSCENE_MODEL_NAME).toBe('qwen-vl-max');
    expect(process.env.MIDSCENE_MODEL_FAMILY).toBe('qwen-vl');
    expect(process.env.MIDSCENE_PLANNING_MODEL_NAME).toBe('qwen3-vl-plus');
    expect(process.env.MIDSCENE_INSIGHT_MODEL_BASE_URL).toBe('https://vision.example.com/v1');
    expect(process.env.MIDSCENE_INSIGHT_MODEL_API_KEY).toBe('sk-vision');
    expect(process.env.MIDSCENE_INSIGHT_MODEL_NAME).toBe('qwen-vl-max');
    expect(process.env.MIDSCENE_INSIGHT_MODEL_FAMILY).toBe('qwen-vl');
  });

  it('规划模型缺 Base URL / 模型名：只写默认槽位，不写 planning 槽位（避免 planning 配置不完整报错）', () => {
    const written = applyExecutionModel({ baseUrl: null, apiKey: '  ', modelName: 'qwen3-vl-plus', modelFamily: undefined });
    expect(written).toEqual(['MIDSCENE_MODEL_NAME']);
    expect(process.env.MIDSCENE_MODEL_BASE_URL).toBe('own-value');
    expect(process.env.MIDSCENE_MODEL_API_KEY).toBe('own-value');
    expect(process.env.MIDSCENE_MODEL_NAME).toBe('qwen3-vl-plus');
    expect(process.env.MIDSCENE_MODEL_FAMILY).toBe('own-value');
    for (const key of PLANNING_KEYS) expect(process.env[key]).toBe('own-value');
  });

  it('视觉模型不完整（缺 Base URL 或模型名）：恢复执行端自身的视觉配置', () => {
    applyExecutionModel({ ...planningModel, ...visionModel });
    const written = applyExecutionModel({ ...planningModel, visionBaseUrl: null, visionModelName: 'qwen-vl-max' });
    expect(written).toEqual([...DEFAULT_KEYS, ...PLANNING_KEYS]);
    for (const key of VISION_KEYS) expect(process.env[key]).toBe('own-value');
  });

  it('未下发（null / undefined）：三组变量都恢复为执行端自身配置，不沿用上一次下发的值', () => {
    applyExecutionModel({ ...planningModel, ...visionModel });
    expect(applyExecutionModel(null)).toEqual([]);
    for (const key of ALL_KEYS) expect(process.env[key]).toBe('own-value');

    applyExecutionModel({ ...visionModel, modelName: 'other-model' } as never);
    expect(applyExecutionModel(undefined)).toEqual([]);
    for (const key of ALL_KEYS) expect(process.env[key]).toBe('own-value');
  });

  it('执行端自身没有配置某个变量：未下发时该变量保持不存在', async () => {
    vi.resetModules();
    delete process.env.MIDSCENE_MODEL_FAMILY;
    delete process.env.MIDSCENE_INSIGHT_MODEL_NAME;
    const fresh = await import('../src/core/execution-model.js');
    fresh.applyExecutionModel({ ...planningModel, ...visionModel });
    expect(process.env.MIDSCENE_MODEL_FAMILY).toBe('qwen-vl');
    expect(process.env.MIDSCENE_INSIGHT_MODEL_NAME).toBe('qwen-vl-max');
    fresh.applyExecutionModel(null);
    expect(process.env.MIDSCENE_MODEL_FAMILY).toBeUndefined();
    expect(process.env.MIDSCENE_INSIGHT_MODEL_NAME).toBeUndefined();
  });

  it('队列任务映射：executionModel 从用例输入带到队列任务', async () => {
    const { toQueueTask } = await import('../src/core/execution-record.js');
    const model = { ...planningModel, ...visionModel };
    const task = toQueueTask('ex-1', { id: 'c1', name: '用例', nlp: '打开首页', executionModel: model },
      { EXECUTION_TIMEOUT_MS: 1000, BROWSER_HEADLESS: true, OBSERVABILITY_ENABLED: false });
    expect(task.executionModel).toEqual(model);
    const plain = toQueueTask('ex-2', { id: 'c1', name: '用例', nlp: '打开首页' },
      { EXECUTION_TIMEOUT_MS: 1000, BROWSER_HEADLESS: true, OBSERVABILITY_ENABLED: false });
    expect(plain.executionModel).toBeUndefined();
  });
});
