import { describe, it, expect, vi } from 'vitest';
import {
  buildStepPlan,
  parseCallerScriptLine,
  codeActionSteps,
  nlpStepLines,
  yamlTaskLabels,
  hasOpenPageStep,
} from '../src/core/step-plan.js';
import { StepReporter } from '../src/core/step-reporter.js';
import { StepTracker } from '../src/core/step-tracker.js';

describe('step-plan：步骤清单构建', () => {
  it('NLP：每行一步，stripDynamicTag 后按非空行计', () => {
    const plan = buildStepPlan({ mode: 'NLP', nlp: '打开首页\n[动态]输入验证码\n点击查询' });
    expect(plan.loginCount).toBe(0);
    expect(plan.steps.map((s) => s.label)).toEqual(['打开首页', '输入验证码', '点击查询']);
    expect(plan.steps.every((s) => s.phase === 'business')).toBe(true);
    expect(plan.steps.map((s) => s.index)).toEqual([1, 2, 3]);
    expect(nlpStepLines('a\n\n b ')).toEqual(['a', 'b']);
  });

  it('NLP：存在目标地址时新增“打开页面”步骤 0，业务步骤序号仍从 1 开始', () => {
    const plan = buildStepPlan({ mode: 'NLP', nlp: '输入账号\n点击登录', targetUrl: 'http://example.com' });
    expect(plan.steps.map((s) => [s.index, s.label, s.phase])).toEqual([
      [0, '打开页面', 'business'],
      [1, '输入账号', 'business'],
      [2, '点击登录', 'business'],
    ]);
    expect(plan.loginCount).toBe(0);
    expect(plan.businessOffset).toBe(0);
  });

  it('NLP：登录阶段 + 目标地址时步骤 0 在最前，登录步骤 1..k，业务步骤从 k+1 开始', () => {
    const plan = buildStepPlan({
      mode: 'NLP',
      nlp: '查询订单',
      targetUrl: 'http://example.com',
      loginMethod: { id: 'lm1', type: 'local', loginUrl: 'http://example.com/login', username: 'u', password: 'p' },
    });
    expect(plan.loginCount).toBe(4);
    expect(plan.businessOffset).toBe(4);
    expect(plan.steps.map((s) => s.index)).toEqual([0, 1, 2, 3, 4, 5]);
    expect(plan.steps[0]).toMatchObject({ index: 0, label: '打开页面', phase: 'business' });
    expect(plan.steps[5]).toMatchObject({ index: 5, label: '查询订单', phase: 'business' });
    expect(hasOpenPageStep({ mode: 'NLP', loginMethod: { id: 'lm1', type: 'local', loginUrl: 'http://example.com/login' } })).toBe(true);
    expect(hasOpenPageStep({ mode: 'NLP', targetUrl: 'http://example.com', loginMethod: { id: 'lm1', type: 'local' } })).toBe(false);
    expect(hasOpenPageStep({ mode: 'YAML', targetUrl: 'http://example.com' })).toBe(false);
  });

  it('登录阶段：账号/密码/补充步骤/点击登录/等待登录完成，排在业务步骤之前', () => {
    const plan = buildStepPlan({
      mode: 'NLP',
      nlp: '查询订单\n断言结果',
      loginMethod: {
        id: 'lm1', type: 'local', username: 'admin', password: 'secret',
        stepsNlp: '[动态] 输入验证码\n选择角色',
      },
    });
    expect(plan.loginCount).toBe(6);
    expect(plan.businessOffset).toBe(6);
    expect(plan.steps.slice(0, 6).map((s) => s.phase)).toEqual(['login', 'login', 'login', 'login', 'login', 'login']);
    expect(plan.steps.slice(0, 6).map((s) => s.label)).toEqual(['输入账号', '输入密码', '输入验证码', '选择角色', '点击登录按钮', '等待登录完成']);
    expect(plan.steps.slice(6).map((s) => s.label)).toEqual(['查询订单', '断言结果']);
    expect(plan.steps.slice(6).map((s) => s.index)).toEqual([7, 8]);
    // 步骤文案不泄露账号密码
    expect(JSON.stringify(plan.steps)).not.toContain('admin');
    expect(JSON.stringify(plan.steps)).not.toContain('secret');
  });

  it('YAML：每个 tasks[].name 一步；缺省名称回退 任务N', () => {
    const plan = buildStepPlan({
      mode: 'YAML',
      yamlScript: 'web:\n  url: http://x\ntasks:\n  - name: 登录前检查\n    flow:\n      - aiAct: 检查\n  - flow:\n      - aiAct: 不带名称\n',
    });
    expect(plan.steps.map((s) => s.label)).toEqual(['登录前检查', '任务2']);
    expect(yamlTaskLabels('not: [valid')).toEqual([]);
  });

  it('CODE：动作调用代码行一步，行号映射包含登录偏移', () => {
    const script = [
      '// comment',
      'async function run(stp) {',
      '  const page = stp.page;',
      '  await stp.goto(page, "http://x"); // 打开',
      '  await stp.click(page, ["#a"], "点击按钮");',
      '  await page.waitForTimeout(500);',
      '  for (const x of [1, 2]) {',
      '    await stp.ai(page, "循环步骤");',
      '  }',
      '}',
    ].join('\n');
    const code = codeActionSteps(script);
    expect(code.labels).toHaveLength(4);
    expect(Object.keys(code.byLine).map(Number)).toEqual([4, 5, 6, 8]);
    const plan = buildStepPlan({
      mode: 'CODE', script,
      loginMethod: { id: 'lm1', type: 'cas', username: 'u', password: 'p' },
    });
    expect(plan.loginCount).toBe(4);
    expect(plan.businessOffset).toBe(4);
    expect(plan.codeStepsByLine[4]).toBe(5);
    expect(plan.codeStepsByLine[8]).toBe(8);
    expect(plan.steps.at(-1)?.label).toContain('循环步骤');
  });

  it('parseCallerScriptLine：真实 new Function 栈帧行号按包装偏移还原', async () => {
    let captured = '';
    const capture = () => { captured = new Error().stack || ''; };
    const script = ['async function run(stp) {', '  capture();', '}'].join('\n');
    const factory = new Function('capture', `"use strict";\n${script}\n;return run();`);
    await factory(capture);
    expect(parseCallerScriptLine(captured)).toBe(2);
    expect(parseCallerScriptLine('at async <anonymous>:10:3')).toBe(7);
    expect(parseCallerScriptLine('no lines')).toBeNull();
    expect(parseCallerScriptLine('at async <anonymous>:4:3')).toBe(1);
  });
});

describe('StepReporter：HTTP 上报协议与失败策略', () => {
  it('上报计划、步结束（含截图）与终态快照', async () => {
    const calls: Array<{ url: string; init: any }> = [];
    const fetchMock = vi.fn(async (url: any, init: any) => {
      calls.push({ url: String(url), init });
      return { ok: true, status: 200 } as any;
    });
    const reporter = new StepReporter('exec-1', 42, {
      baseUrl: 'http://platform/api/platform/internal/reports/',
      token: 't'.repeat(32),
      fetchImpl: fetchMock as any,
      retries: 0,
    });
    await reporter.reportPlan([{ index: 1, label: '打开首页', phase: 'business' }]);
    await reporter.finishStep({ index: 1, status: 'success', durationMs: 120, screenshot: 'BASE64' });
    await reporter.reportSnapshot();

    expect(calls.map((c) => c.url)).toEqual([
      'http://platform/api/platform/internal/reports/42/steps/plan',
      'http://platform/api/platform/internal/reports/42/steps/1/finish',
      'http://platform/api/platform/internal/reports/42/steps/snapshot',
    ]);
    expect(calls[0].init.headers['x-report-upload-token']).toBe('t'.repeat(32));
    expect(JSON.parse(calls[0].init.body)).toEqual({
      executionId: 'exec-1', steps: [{ index: 1, label: '打开首页', phase: 'business' }],
    });
    expect(JSON.parse(calls[1].init.body)).toMatchObject({
      executionId: 'exec-1', index: 1, status: 'success', durationMs: 120, screenshot: 'BASE64',
    });
    expect(JSON.parse(calls[2].init.body)).toEqual({
      executionId: 'exec-1', steps: [{ index: 1, status: 'success', durationMs: 120 }],
    });
  });

  it('网络失败重试 2 次后放弃且不抛异常；4xx 不重试', async () => {
    const fetchMock = vi.fn(async () => { throw new Error('network down'); });
    const reporter = new StepReporter('exec-2', 7, {
      baseUrl: 'http://p', token: 'x'.repeat(32), fetchImpl: fetchMock as any, retries: 2, timeoutMs: 100,
    });
    await expect(reporter.finishStep({ index: 1, status: 'error', errorMessage: 'boom' })).resolves.toBeUndefined();
    expect(fetchMock).toHaveBeenCalledTimes(3);

    const four = vi.fn(async () => ({ ok: false, status: 400 }) as any);
    const reporter2 = new StepReporter('exec-3', 8, {
      baseUrl: 'http://p', token: 'x'.repeat(32), fetchImpl: four as any, retries: 2,
    });
    await reporter2.finishStep({ index: 1, status: 'success' });
    expect(four).toHaveBeenCalledTimes(1);
  });

  it('无 reportId 时静默 no-op（调试执行）', async () => {
    const fetchMock = vi.fn();
    const reporter = new StepReporter('exec-debug', undefined, {
      baseUrl: 'http://p', token: 'x'.repeat(32), fetchImpl: fetchMock as any,
    });
    await reporter.reportPlan([{ index: 1, label: 'x', phase: 'business' }]);
    await reporter.finishStep({ index: 1, status: 'success' });
    await reporter.reportSnapshot();
    expect(reporter.isEnabled).toBe(false);
    expect(fetchMock).not.toHaveBeenCalled();
  });
});

describe('StepTracker：耗时与截图', () => {
  it('步骤 0（打开页面）也能开始计时、截图并上报', async () => {
    const posts: any[] = [];
    const reporter = {
      finishStep: vi.fn(async (input: any) => { posts.push(input); }),
    } as unknown as StepReporter;
    const tracker = new StepTracker(reporter);
    const shot = Buffer.from('open-page');
    const fakePage: any = {
      isClosed: () => false,
      screenshot: vi.fn(async () => shot),
    };
    tracker.setPage(fakePage);
    tracker.start(0);
    await tracker.finish(0, 'success');
    expect(posts).toHaveLength(1);
    expect(posts[0]).toMatchObject({ index: 0, status: 'success', screenshot: shot.toString('base64') });
    expect(typeof posts[0].durationMs).toBe('number');
  });

  it('finish 截取 JPEG 并按步上报，截图失败不影响状态', async () => {
    const posts: any[] = [];
    const reporter = {
      finishStep: vi.fn(async (input: any) => { posts.push(input); }),
    } as unknown as StepReporter;
    const tracker = new StepTracker(reporter);
    const shot = Buffer.from('jpeg-bytes');
    const fakePage: any = {
      isClosed: () => false,
      screenshot: vi.fn(async () => shot),
    };
    tracker.setPage(fakePage);
    tracker.start(3);
    await tracker.finish(3, 'success');
    expect(posts).toHaveLength(1);
    expect(posts[0]).toMatchObject({ index: 3, status: 'success', screenshot: shot.toString('base64') });
    expect(typeof posts[0].durationMs).toBe('number');

    const brokenPage: any = { isClosed: () => false, screenshot: vi.fn(async () => { throw new Error('shot failed'); }) };
    tracker.setPage(brokenPage);
    tracker.start(4);
    await tracker.finish(4, 'error', new Error('断言失败'));
    expect(posts[1]).toMatchObject({ index: 4, status: 'error', errorMessage: '断言失败' });
    expect(posts[1].screenshot).toBeUndefined();
  });
});
