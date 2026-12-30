/**
 * 统一步骤 opType 分发器单测（不启动真实浏览器，用假 agent/page）。
 * 覆盖：opType 解析（结构化意图→aiAct）、params 渲染、分发到正确 agent 方法、缓存开关、文件判定。
 */
import { describe, it, expect } from 'vitest';
import { resolveOpType, renderSteps, dispatchStep, isFileOp, isExtractOp, renderStepWithRuntime, recordRuntimeOutput } from '../src/core/steps-dispatch.js';
import { buildStepPlan } from '../src/core/step-plan.js';
import type { StepInput } from '../src/models/test-case.js';

function fakeAgent() {
  const calls: Array<{ method: string; args: unknown[] }> = [];
  const rec = (method: string) => async (...args: unknown[]) => { calls.push({ method, args }); return `${method}-result`; };
  const agent: any = {
    aiAct: rec('aiAct'), aiTap: rec('aiTap'), aiInput: rec('aiInput'), aiHover: rec('aiHover'),
    aiAssert: rec('aiAssert'), aiWaitFor: rec('aiWaitFor'), aiQuery: rec('aiQuery'), aiBoolean: rec('aiBoolean'),
    aiNumber: rec('aiNumber'), aiString: rec('aiString'), aiAsk: rec('aiAsk'), aiLocate: rec('aiLocate'),
    aiKeyboardPress: rec('aiKeyboardPress'), aiClearInput: rec('aiClearInput'), aiRightClick: rec('aiRightClick'),
    aiDoubleClick: rec('aiDoubleClick'), evaluateJavaScript: rec('evaluateJavaScript'),
  };
  return { agent, calls };
}

function fakePage() {
  const calls: Array<{ method: string; args: unknown[] }> = [];
  const rec = (method: string) => async (...args: unknown[]) => { calls.push({ method, args }); };
  const page: any = { goto: rec('goto'), reload: rec('reload'), goBack: rec('goBack'), goForward: rec('goForward'), waitForTimeout: rec('waitForTimeout') };
  return { page, calls };
}

describe('resolveOpType', () => {
  it('结构化意图 select/datePicker/check → aiAct；提取/导航/精确动作映射', () => {
    expect(resolveOpType({ type: 'select' })).toBe('aiAct');
    expect(resolveOpType({ type: 'datePicker' })).toBe('aiAct');
    expect(resolveOpType({ type: 'check' })).toBe('aiAct');
    expect(resolveOpType({ type: 'query' })).toBe('aiQuery');
    expect(resolveOpType({ type: 'ask' })).toBe('aiAsk');
    expect(resolveOpType({ type: 'locate' })).toBe('aiLocate');
    expect(resolveOpType({ type: 'reload' })).toBe('reload');
    expect(resolveOpType({ type: 'tap' })).toBe('aiTap');
    expect(resolveOpType({ type: 'unknown' })).toBe('aiAct');
    expect(resolveOpType({ opType: 'aiAssert', type: 'act' })).toBe('aiAssert');
  });
});

describe('renderSteps', () => {
  it('用 params 渲染 intent 与 params 内占位符', () => {
    const steps: StepInput[] = [{ type: 'input', intent: '输入 ${case.payee}', params: { locate: '账号框', value: '${case.payee}' } }];
    const out = renderSteps(steps, { 'case.payee': '6222021234567890' });
    expect(out[0].intent).toBe('输入 6222021234567890');
    expect(out[0].params?.value).toBe('6222021234567890');
  });
});

describe('dispatchStep', () => {
  it('默认 aiAct(intent)，cacheable:false 注入 opts', async () => {
    const { agent, calls } = fakeAgent();
    const { page } = fakePage();
    await dispatchStep(agent, page, { type: 'act', intent: '选择付款账户', cacheable: false });
    expect(calls[0].method).toBe('aiAct');
    expect(calls[0].args[0]).toBe('选择付款账户');
    expect(calls[0].args[1]).toMatchObject({ cacheable: false });
  });

  it('精确动作 aiTap/aiInput 分发到对应方法', async () => {
    const { agent, calls } = fakeAgent();
    const { page } = fakePage();
    await dispatchStep(agent, page, { type: 'tap', params: { locate: '提交按钮' } });
    await dispatchStep(agent, page, { type: 'input', params: { locate: '账号框', value: '6222' } });
    expect(calls[0].method).toBe('aiTap');
    expect(calls[0].args[0]).toBe('提交按钮');
    expect(calls[1].method).toBe('aiInput');
    expect(calls[1].args[1]).toMatchObject({ value: '6222' });
  });

  it('提取 aiQuery 返回提取值；sleep/gotoUrl 走 page', async () => {
    const { agent, calls } = fakeAgent();
    const { page, calls: pageCalls } = fakePage();
    const r = await dispatchStep(agent, page, { type: 'query', params: { demand: '提取流水号' } });
    expect(r).toBe('aiQuery-result');
    expect(calls[0].method).toBe('aiQuery');
    await dispatchStep(agent, page, { type: 'sleep', params: { ms: 2000 } });
    await dispatchStep(agent, page, { type: 'gotoUrl', params: { url: 'https://x.test' } });
    expect(pageCalls[0]).toMatchObject({ method: 'waitForTimeout', args: [2000] });
    expect(pageCalls[1].method).toBe('goto');
  });

  it('文件三件套判定', () => {
    expect(isFileOp({ type: 'uploadFile' })).toBe(true);
    expect(isFileOp({ type: 'downloadFile' })).toBe(true);
    expect(isFileOp({ type: 'assertFile' })).toBe(true);
    expect(isFileOp({ type: 'act' })).toBe(false);
  });
});

describe('buildStepPlan steps 模式', () => {
  it('有 steps 时按名称/意图生成业务步骤标签', () => {
    const plan = buildStepPlan({
      mode: 'NLP',
      steps: [
        { type: 'gotoUrl', name: '打开首页', intent: '打开 https://x.test' },
        { type: 'act', name: '选择账户', intent: '选择付款账户' },
      ],
    });
    const business = plan.steps.filter((s) => s.phase === 'business');
    expect(business.map((s) => s.label)).toEqual(['打开首页', '选择账户']);
  });
});

describe('runtime 作用域（Phase 3）', () => {
  it('isExtractOp 判定提取类', () => {
    expect(isExtractOp({ type: 'query' })).toBe(true);
    expect(isExtractOp({ type: 'ask' })).toBe(true);
    expect(isExtractOp({ type: 'locate' })).toBe(true);
    expect(isExtractOp({ type: 'act' })).toBe(false);
    expect(isExtractOp({ type: 'tap' })).toBe(false);
  });

  it('recordRuntimeOutput 提取步写 runtime.X；非提取/无 output 不写', () => {
    const runtime: Record<string, string> = {};
    recordRuntimeOutput(runtime, { type: 'query', output: 'runtime.txnId' }, 'TX123');
    expect(runtime['runtime.txnId']).toBe('TX123');
    recordRuntimeOutput(runtime, { type: 'number', output: 'amount' }, 100);
    expect(runtime['runtime.amount']).toBe('100');
    recordRuntimeOutput(runtime, { type: 'query', output: 'runtime.obj' }, { a: 1 });
    expect(runtime['runtime.obj']).toBe('{"a":1}');
    recordRuntimeOutput(runtime, { type: 'act', output: 'runtime.x' }, 'ignored');
    expect(runtime['runtime.x']).toBeUndefined();
    recordRuntimeOutput(runtime, { type: 'query' }, 'no-output');
    expect(Object.keys(runtime)).toHaveLength(3);
  });

  it('renderStepWithRuntime 动态解析 ${runtime.*}', () => {
    const runtime = { 'runtime.txnId': 'TX999' };
    const step = { type: 'assert', intent: '断言流水号 ${runtime.txnId}', params: { assertion: '流水号=${runtime.txnId}' } };
    const out = renderStepWithRuntime(step as any, runtime);
    expect(out.intent).toBe('断言流水号 TX999');
    expect(out.params?.assertion).toBe('流水号=TX999');
  });

  it('提取→后续引用 端到端（fake agent）', async () => {
    const { agent } = fakeAgent();
    const { page } = fakePage();
    const runtime: Record<string, string> = {};
    const q = { type: 'query', output: 'runtime.txnId', params: { demand: '提取流水号' } };
    const r = await dispatchStep(agent, page, q as any);
    recordRuntimeOutput(runtime, q as any, r);
    expect(runtime['runtime.txnId']).toBe('aiQuery-result');
    const next = renderStepWithRuntime({ type: 'act', intent: '校验 ${runtime.txnId}' } as any, runtime);
    expect(next.intent).toBe('校验 aiQuery-result');
  });
});