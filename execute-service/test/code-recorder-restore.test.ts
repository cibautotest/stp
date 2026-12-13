import { describe, it, expect, beforeEach, afterEach, vi } from 'vitest';
import fs from 'node:fs/promises';
import path from 'node:path';
import { CodeRecorder } from '../src/recorder/code-recorder.js';
import { logger } from '../src/utils/logger.js';

/**
 * 录制脚本"值→占位符"反向还原单测。
 * 用临时缓存文件（midscene_run/cache/<id>.cache.yaml）模拟 Midscene plan 缓存，用完即删。
 */
const CACHE_DIR = path.resolve('midscene_run/cache');
const CASE_ID = `test-rec-restore-${process.pid}`;
const CACHE_FILE = path.join(CACHE_DIR, `${CASE_ID}.cache.yaml`);

function planCache(entries: Array<{ prompt: string; flow: Array<Record<string, unknown>> }>): string {
  const caches = entries.map((e) => ({
    type: 'plan',
    prompt: e.prompt,
    yamlWorkflow: JSON.stringify({ tasks: [{ flow: e.flow }] }),
  }));
  return JSON.stringify({ caches });
}

async function writeCache(content: string): Promise<void> {
  await fs.mkdir(CACHE_DIR, { recursive: true });
  await fs.writeFile(CACHE_FILE, content, 'utf8');
}

const recorder = new CodeRecorder();
const base = { executionId: `ex-${process.pid}`, caseId: CASE_ID, caseName: 'c', mode: 'NLP' as const };

beforeEach(async () => {
  await fs.mkdir(CACHE_DIR, { recursive: true });
});
afterEach(async () => {
  await fs.rm(CACHE_FILE, { force: true });
  vi.restoreAllMocks();
});

describe('code recorder placeholder restore', () => {
  it('单参数还原：fill 的值整体等于参数值 → ${name}', async () => {
    await writeCache(planCache([{
      prompt: '在客户姓名框输入 张三',
      flow: [{ aiTap: '客户姓名框' }, { aiInput: '输入', value: '张三' }],
    }]));
    const script = await recorder.generateScript({
      ...base, nlp: '在客户姓名框输入 张三', rawNlp: '在客户姓名框输入 ${custName}', params: { custName: '张三' },
    });
    expect(script).toContain('stp.fill(page, [], "输入", "${custName}")');
    expect(script).not.toContain('"张三"');
  });

  it('还原结果为字符串字面量（双引号），不落在模板字符串反引号内', async () => {
    await writeCache(planCache([{
      prompt: '在客户姓名框输入 张三',
      flow: [{ aiTap: '客户姓名框' }, { aiInput: '输入', value: '张三' }],
    }]));
    const script = await recorder.generateScript({
      ...base, nlp: '在客户姓名框输入 张三', rawNlp: '在客户姓名框输入 ${custName}', params: { custName: '张三' },
    });
    expect(script).toContain('"${custName}"');
    expect(script).not.toContain('`${');
  });

  it('不做子串替换：值仅包含参数值 → 保持字面量', async () => {
    await writeCache(planCache([{
      prompt: '输入订单号',
      flow: [{ aiTap: '订单号框' }, { aiInput: '输入', value: 'order_12_detail' }],
    }]));
    const script = await recorder.generateScript({
      ...base, nlp: '输入订单号', rawNlp: '输入订单号 ${id}', params: { id: '12' },
    });
    expect(script).toContain('"order_12_detail"');
    expect(script).not.toContain('${id}');
  });

  it('候选按步骤限定：第 2 行无占位符，其值即使等于第 1 行参数值也不还原', async () => {
    await writeCache(planCache([
      { prompt: '第一行 x', flow: [{ aiTap: 'A框' }, { aiInput: '输入', value: 'x' }] },
      { prompt: '第二行 固定', flow: [{ aiTap: 'B框' }, { aiInput: '输入', value: 'x' }] },
    ]));
    const script = await recorder.generateScript({
      ...base,
      nlp: '第一行 x\n第二行 固定',
      rawNlp: '第一行 ${a}\n第二行 固定',
      params: { a: 'x' },
    });
    const fills = script!.split('\n').filter((l) => l.includes('stp.fill('));
    expect(fills).toHaveLength(2);
    expect(fills[0]).toContain('"${a}"');
    expect(fills[1]).toContain('"x"');
  });

  it('空值不参与还原', async () => {
    await writeCache(planCache([{
      prompt: '清空输入框',
      flow: [{ aiTap: 'A框' }, { aiInput: '输入', value: '' }],
    }]));
    const script = await recorder.generateScript({
      ...base, nlp: '清空输入框', rawNlp: '清空输入框 ${a}', params: { a: '' },
    });
    expect(script).toContain('stp.fill(page, [], "输入", "")');
    expect(script).not.toContain('${a}');
  });

  it('参数值未出现在动作中 → 保持字面量并记录告警', async () => {
    const warn = vi.spyOn(logger, 'warn').mockImplementation(() => undefined);
    await writeCache(planCache([{
      prompt: '输入 2',
      flow: [{ aiTap: 'A框' }, { aiInput: '输入', value: '2' }],
    }]));
    const script = await recorder.generateScript({
      ...base, nlp: '输入 2', rawNlp: '输入 ${a}', params: { a: '1' },
    });
    expect(script).toContain('"2"');
    expect(warn).toHaveBeenCalledWith(expect.objectContaining({ names: ['a'] }), expect.stringContaining('未能还原'));
  });

  it('不含占位符（未传 rawNlp / params）时输出与现状逐字节一致', async () => {
    await writeCache(planCache([{
      prompt: '在客户姓名框输入 张三',
      flow: [{ aiTap: '客户姓名框' }, { aiInput: '输入', value: '张三' }],
    }]));
    const input = { ...base, nlp: '在客户姓名框输入 张三' };
    const legacy = await recorder.generateScript(input);
    const withEmpty = await recorder.generateScript({ ...input, rawNlp: '在客户姓名框输入 张三', params: {} });
    const strip = (s: string | null) => s!.split('\n').filter((l) => !l.includes('录制时间')).join('\n');
    expect(strip(withEmpty)).toBe(strip(legacy));
    expect(legacy).toContain('"张三"');
  });

  it('YAML 模式：按 flow item 的原始占位符还原', async () => {
    await writeCache(planCache([{
      prompt: '输入 张三',
      flow: [{ aiTap: 'A框' }, { aiInput: '输入', value: '张三' }],
    }]));
    const script = await recorder.generateScript({
      ...base, mode: 'YAML',
      yamlScript: 'tasks:\n  - name: t\n    flow:\n      - aiInput: 输入 张三\n        value: 张三\n',
      rawYamlScript: 'tasks:\n  - name: t\n    flow:\n      - aiInput: 输入 ${custName}\n        value: ${custName}\n',
      params: { custName: '张三' },
    });
    // 值与 semantic（AI 兜底提示）均还原为占位符
    expect(script).toContain('stp.fill(page, [], "输入 ${custName}", "${custName}")');
  });

  it('@ai 步骤：语义中的参数值 → 占位符（未命中 plan 缓存时也保留参数化）', async () => {
    const warn = vi.spyOn(logger, 'warn').mockImplementation(() => undefined);
    const script = await recorder.generateScript({
      ...base, nlp: '输入test111', rawNlp: '输入${paramKey}', params: { paramKey: 'test111' },
    });
    expect(script).toContain('stp.ai(page, "输入${paramKey}")');
    expect(script).not.toContain('test111');
    expect(warn).not.toHaveBeenCalledWith(expect.anything(), expect.stringContaining('未能还原'));
  });

  it('参数值与固定文本拼接：动作值只含参数值的一部分 → 按原文对齐还原子串', async () => {
    await writeCache(planCache([{
      prompt: '用例名称输入test111自动化用例',
      flow: [{ aiTap: '用例名称输入框' }, { aiInput: '用例名称输入test111自动化用例', value: 'test111自动化用例' }],
    }]));
    const script = await recorder.generateScript({
      ...base, nlp: '用例名称输入test111自动化用例', rawNlp: '用例名称输入${paramKey}自动化用例', params: { paramKey: 'test111' },
    });
    expect(script).toContain('"${paramKey}自动化用例"');
    expect(script).not.toContain('test111');
  });

  it('同一参数在一行出现两次：两次出现均还原', async () => {
    await writeCache(planCache([{
      prompt: '在搜索框输入test111后点搜索test111',
      flow: [{ aiTap: '搜索框' }, { aiInput: '搜索框', value: 'test111' }],
    }]));
    const script = await recorder.generateScript({
      ...base,
      nlp: '在搜索框输入test111后点搜索test111',
      rawNlp: '在搜索框输入${paramKey}后点搜索${paramKey}',
      params: { paramKey: 'test111' },
    });
    expect(script).not.toContain('test111');
    expect(script).toContain('"${paramKey}"');
  });

  it('占位符只被字段部分覆盖 → 该字段保持字面量（不产生半个占位符）', async () => {
    await writeCache(planCache([{
      prompt: '输入test111',
      flow: [{ aiTap: 'A框' }, { aiInput: '输入test', value: 'test' }],
    }]));
    const script = await recorder.generateScript({
      ...base, nlp: '输入test111', rawNlp: '输入${paramKey}', params: { paramKey: 'test111' },
    });
    expect(script).toContain('"test"');
    expect(script).not.toContain('${paramKey}test');
  });

  it('targetUrl 中的参数值 → 占位符', async () => {
    const script = await recorder.generateScript({
      ...base, nlp: '打开页面', rawNlp: '打开页面',
      targetUrl: 'http://host/order/test111', rawTargetUrl: 'http://host/order/${paramKey}',
      params: { paramKey: 'test111' },
    });
    expect(script).toContain('stp.goto(page, "http://host/order/${paramKey}")');
    expect(script).not.toContain('test111');
  });

  it('整行注释里不出现 ${…}：平台会把注释里的示例写法当成用例引用的参数（如 ${name}）', async () => {
    const script = await recorder.generateScript({
      ...base, nlp: '打开页面', rawNlp: '打开页面',
      targetUrl: 'http://host/order/test111', rawTargetUrl: 'http://host/order/${paramKey}',
      params: { paramKey: 'test111' },
    });
    const commentLines = script.split('\n').filter((l) => /^\s*\/\//.test(l));
    expect(commentLines.length).toBeGreaterThan(0);
    expect(commentLines.filter((l) => l.includes('${'))).toEqual([]);
    expect(script).toContain('"http://host/order/${paramKey}"');
  });
});
