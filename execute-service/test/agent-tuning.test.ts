import { describe, it, expect } from 'vitest';
import { mergeAgentTuning, applyFlowDeepLocate, applyTasksDeepLocate } from '../src/models/test-case.js';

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

/**
 * Midscene 1.12.2 只在动作调用级读取 deepLocate（Agent 构造参数里的 deepLocate 不生效），
 * 因此 YAML 模式需把调优值注入每个定位类 flow 动作。
 */
describe('applyTasksDeepLocate / applyFlowDeepLocate', () => {
  it('deepLocate=true 注入定位类动作，跳过断言/等待/自定义步骤，且不修改入参', () => {
    const tasks = [{
      name: '查询',
      flow: [
        { aiTap: '查询按钮' },
        { aiInput: '搜索框', value: '关键字' },
        { aiAct: '点击查询' },
        { aiHover: '下拉菜单' },
        { aiScroll: '结果列表', direction: 'down' },
        { aiKeyboardPress: 'Enter', locate: '搜索框' },
        { aiAssert: '页面包含查询结果' },
        { aiWaitFor: '加载完成' },
        { sleep: 1000 },
        { formFill: [{ type: 'input', field: '姓名', value: '张三' }] },
        { uploadFile: '附件按钮', file: 'a.pdf' },
      ],
    }];
    const out = applyTasksDeepLocate(tasks, true);
    const flow = out[0].flow as Array<Record<string, unknown>>;
    expect(flow[0]).toEqual({ aiTap: '查询按钮', deepLocate: true });
    expect(flow[1]).toEqual({ aiInput: '搜索框', value: '关键字', deepLocate: true });
    expect(flow[2]).toEqual({ aiAct: '点击查询', deepLocate: true });
    expect(flow[3]).toEqual({ aiHover: '下拉菜单', deepLocate: true });
    expect(flow[4]).toEqual({ aiScroll: '结果列表', direction: 'down', deepLocate: true });
    expect(flow[5]).toEqual({ aiKeyboardPress: 'Enter', locate: '搜索框', deepLocate: true });
    expect(flow[6]).toEqual({ aiAssert: '页面包含查询结果' });
    expect(flow[7]).toEqual({ aiWaitFor: '加载完成' });
    expect(flow[8]).toEqual({ sleep: 1000 });
    expect(flow[9]).toEqual({ formFill: [{ type: 'input', field: '姓名', value: '张三' }] });
    expect(flow[10]).toEqual({ uploadFile: '附件按钮', file: 'a.pdf' });
    // 不修改入参
    expect(tasks[0].flow[0]).toEqual({ aiTap: '查询按钮' });
  });

  it('deepLocate=false 显式关闭；null / undefined 原样返回（不注入）', () => {
    const tasks = [{ name: 't', flow: [{ aiTap: '按钮' }] }];
    expect(applyTasksDeepLocate(tasks, false)[0].flow[0]).toEqual({ aiTap: '按钮', deepLocate: false });
    expect(applyTasksDeepLocate(tasks, null)).toBe(tasks);
    expect(applyTasksDeepLocate(tasks, undefined)).toBe(tasks);
  });

  it('显式调优值覆盖 flow 项已有的 deepLocate（请求优先于 YAML）', () => {
    expect(applyFlowDeepLocate([{ aiTap: '按钮', deepLocate: true }], false))
      .toEqual([{ aiTap: '按钮', deepLocate: false }]);
  });

  it('通用 action space 动作的对象写法同步注入到对象内（aiHover 对象形式）', () => {
    expect(applyFlowDeepLocate([{ aiHover: { prompt: '菜单' } }], true))
      .toEqual([{ aiHover: { prompt: '菜单', deepLocate: true }, deepLocate: true }]);
  });

  it('非数组 flow / 非对象项原样保留', () => {
    const tasks = [{ name: 't' }, { name: 't2', flow: ['aiTap: 按钮', null, { aiTap: '确定' }] }] as any[];
    const out = applyTasksDeepLocate(tasks, true);
    expect(out[0]).toEqual({ name: 't' });
    expect((out[1].flow as any[])[0]).toBe('aiTap: 按钮');
    expect((out[1].flow as any[])[1]).toBeNull();
    expect((out[1].flow as any[])[2]).toEqual({ aiTap: '确定', deepLocate: true });
  });
});
