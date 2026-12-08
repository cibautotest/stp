import { describe, it, expect } from 'vitest';
import { mergeAgentTuning } from '../src/models/test-case.js';

/** 请求里的 Midscene 调优项（确认框里勾选）合并到 agent 配置：请求显式传值优先于 YAML agent: 段 */
describe('mergeAgentTuning', () => {
  it('请求未传 → 只用 YAML 里的配置', () => {
    expect(mergeAgentTuning({}, { deepLocate: true, replanningCycleLimit: 4 })).toEqual({ deepLocate: true, replanningCycleLimit: 4 });
  });

  it('请求显式传值覆盖 YAML', () => {
    expect(mergeAgentTuning({ deepLocate: false, replanningCycleLimit: 2 }, { deepLocate: true, replanningCycleLimit: 4 }))
      .toEqual({ deepLocate: false, replanningCycleLimit: 2 });
  });

  it('都没有 → 空对象（Midscene 按默认处理）', () => {
    expect(mergeAgentTuning({ deepLocate: null, replanningCycleLimit: undefined }, {})).toEqual({});
    expect(mergeAgentTuning(undefined, undefined)).toEqual({});
  });
});
