import { describe, it, expect } from 'vitest';
import { normalizeStepContexts, contextOf, buildAiActOptions } from '../src/core/step-contexts.js';
import { renderTaskInput } from '../src/core/placeholder.js';
import { executeAsyncSchema, nullsToUndefined } from '../src/api/schemas.js';
import { toQueueTask } from '../src/core/execution-record.js';

describe('normalizeStepContexts', () => {
  it('保留合法数值键并 trim 值、丢弃空值与非法项', () => {
    const out = normalizeStepContexts({
      '0': '  第一步上下文  ',
      '2': '   ',
      bad: '忽略',
      '-1': '忽略',
      '3': 123 as unknown as string,
      '04': '前导零归一化',
    });
    expect(out).toEqual({ '0': '第一步上下文', '4': '前导零归一化' });
  });

  it('兼容 JSON 字符串 / null / 数组，异常输入返回空对象', () => {
    expect(normalizeStepContexts('{"1":"字符串JSON"}')).toEqual({ '1': '字符串JSON' });
    expect(normalizeStepContexts('{bad')).toEqual({});
    expect(normalizeStepContexts(null)).toEqual({});
    expect(normalizeStepContexts(['a'])).toEqual({});
  });
});

describe('contextOf', () => {
  it('按 0-based 非空行序号取上下文', () => {
    const map = { '0': 'A', '10': 'B' };
    expect(contextOf(map, 0)).toBe('A');
    expect(contextOf(map, 10)).toBe('B');
    expect(contextOf(map, 1)).toBeUndefined();
  });
});

describe('buildAiActOptions', () => {
  it('普通步骤且无上下文返回 undefined（与旧调用一致）', () => {
    expect(buildAiActOptions(false, undefined)).toBeUndefined();
    expect(buildAiActOptions(false, '   ')).toBeUndefined();
  });

  it('有上下文时传给 aiAct 的 context；动态步骤同时带 cacheable:false', () => {
    expect(buildAiActOptions(false, ' 很长的下拉框 ')).toEqual({ context: '很长的下拉框' });
    expect(buildAiActOptions(true, '验证码说明')).toEqual({ cacheable: false, context: '验证码说明' });
    expect(buildAiActOptions(true)).toEqual({ cacheable: false });
  });

  it('深度定位：true/false 透传为动作级 deepLocate；null/undefined 不出现在选项里', () => {
    expect(buildAiActOptions(false, undefined, true)).toEqual({ deepLocate: true });
    expect(buildAiActOptions(true, '上下文', false)).toEqual({ cacheable: false, context: '上下文', deepLocate: false });
    expect(buildAiActOptions(false, undefined, null)).toBeUndefined();
    expect(buildAiActOptions(false, undefined, undefined)).toBeUndefined();
  });
});

describe('renderTaskInput', () => {
  it('stepContexts 中的占位符逐个渲染，未解析的保持原样并记入 unresolved', () => {
    const rendered = renderTaskInput(
      {
        nlp: '点击${env.按钮}',
        stepContexts: { '0': '参考${env.提示}，缺失 ${env.none}' },
      },
      { 'env.按钮': '查询', 'env.提示': '提示文本' },
    );
    expect(rendered.nlp).toBe('点击查询');
    expect(rendered.stepContexts).toEqual({ '0': '参考提示文本，缺失 ${env.none}' });
    expect(rendered.unresolved).toContain('env.none');
    expect(rendered.unresolved).not.toContain('env.提示');
  });
});

describe('执行请求与队列任务透传 stepContexts', () => {
  it('executeAsyncSchema 接受 stepContexts 且 null 归一化为 undefined', () => {
    const parsed = executeAsyncSchema.safeParse({
      id: 'c1', name: 'case', nlp: '点击查询', stepContexts: { '0': '长下拉框' },
    });
    expect(parsed.success).toBe(true);
    if (parsed.success) expect(parsed.data.stepContexts).toEqual({ '0': '长下拉框' });

    const normalized = nullsToUndefined({ nlp: 'x', stepContexts: null });
    expect(normalized.stepContexts).toBeUndefined();
  });

  it('toQueueTask 将 stepContexts 透传到 QueueTask（HTTP 与作业模式共用）', () => {
    const task = toQueueTask('e1', {
      id: 'c1', name: 'case', nlp: '点击查询', stepContexts: { '0': '长下拉框' },
    }, { EXECUTION_TIMEOUT_MS: 60000, BROWSER_HEADLESS: true, OBSERVABILITY_ENABLED: false } as any);
    expect(task.stepContexts).toEqual({ '0': '长下拉框' });
  });
});
