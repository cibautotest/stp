import type { Page } from 'playwright';
import type { PlaywrightAgent } from '@midscene/web/playwright';
import type { StepInput } from '../models/test-case.js';
import { render } from './placeholder.js';

/**
 * 统一步骤 opType 分发器（NLP 模式结构化增强）。
 *
 * 平台下发 steps 数组（唯一真相源）时，引擎逐步骤按 opType 分发到 Midscene agent 方法：
 * 默认 aiAct(intent)（意图驱动），精确单动作→aiTap/aiInput 等，断言→aiAssert，提取→aiQuery 等。
 * select/datePicker/check 为结构化意图类型，opType 编译为 aiAct。无 steps 时退回按行 aiAct（存量兼容）。
 *
 * 与后端 Steps.opTypeOf / 前端 utils/steps.ts 类型注册表保持一致。
 */

const TYPE_OP_TYPE: Record<string, string> = {
  gotoUrl: 'gotoUrl', reload: 'reload', goBack: 'goBack', goForward: 'goForward',
  tap: 'aiTap', input: 'aiInput', hover: 'aiHover', rightClick: 'aiRightClick',
  doubleClick: 'aiDoubleClick', clearInput: 'aiClearInput', scroll: 'aiScroll',
  keyboardPress: 'aiKeyboardPress', assert: 'aiAssert', waitFor: 'aiWaitFor', sleep: 'sleep',
  query: 'aiQuery', boolean: 'aiBoolean', number: 'aiNumber', string: 'aiString', ask: 'aiAsk',
  locate: 'aiLocate', uploadFile: 'uploadFile', downloadFile: 'downloadFile', assertFile: 'assertFile',
  javascript: 'javascript', recordToReport: 'recordToReport',
};

/** 解析步骤 opType：显式 opType 优先，其次按 type 映射，默认 aiAct。 */
export function resolveOpType(step: StepInput): string {
  if (step.opType) return step.opType;
  if (step.type && TYPE_OP_TYPE[step.type]) return TYPE_OP_TYPE[step.type];
  return 'aiAct';
}

function renderValue(v: unknown, params?: Record<string, string>): unknown {
  if (typeof v === 'string') return render(v, params);
  if (Array.isArray(v)) return v.map((x) => renderValue(x, params));
  if (v && typeof v === 'object') {
    const out: Record<string, unknown> = {};
    for (const [k, val] of Object.entries(v)) out[k] = renderValue(val, params);
    return out;
  }
  return v;
}

/** 用平台 params 表渲染步骤 intent 与 params 内的占位符（执行前一次性渲染；runtime 动态解析为 Phase 3）。 */
export function renderSteps(steps: StepInput[], params?: Record<string, string>): StepInput[] {
  return steps.map((s) => ({
    ...s,
    intent: s.intent ? render(s.intent, params) : s.intent,
    params: s.params ? (renderValue(s.params, params) as Record<string, unknown>) : s.params,
  }));
}

function str(v: unknown): string {
  return v == null ? '' : String(v);
}

function locateOpts(step: StepInput, deepLocate?: boolean | null): Record<string, unknown> {
  const opts: Record<string, unknown> = {};
  if (step.cacheable === false) opts.cacheable = false;
  if (deepLocate) opts.deepLocate = true;
  return opts;
}

/**
 * 分发执行单个步骤。提取类返回提取值（Phase 1 暂不写 runtime 作用域，仅返回供调用方记录）。
 * 文件三件套（uploadFile/downloadFile/assertFile）由 YamlRunner 的自定义文件步骤处理，不在此分发。
 */
export async function dispatchStep(
  agent: PlaywrightAgent,
  page: Page,
  step: StepInput,
  deepLocate?: boolean | null,
): Promise<unknown> {
  const op = resolveOpType(step);
  const p = step.params ?? {};
  const intent = step.intent ?? '';
  const opts = locateOpts(step, deepLocate);
  const locate = str(p.locate) || intent;

  switch (op) {
    case 'gotoUrl':
      await page.goto(str(p.url) || intent, { waitUntil: 'domcontentloaded', timeout: 30000 });
      return undefined;
    case 'reload':
      await page.reload({ waitUntil: 'domcontentloaded', timeout: 30000 });
      return undefined;
    case 'goBack':
      await page.goBack({ waitUntil: 'domcontentloaded', timeout: 30000 });
      return undefined;
    case 'goForward':
      await page.goForward({ waitUntil: 'domcontentloaded', timeout: 30000 });
      return undefined;
    case 'sleep':
      await page.waitForTimeout(Number(p.ms) || 0);
      return undefined;
    case 'javascript':
      return agent.evaluateJavaScript(str(p.code));
    case 'aiTap':
      await agent.aiTap(locate, opts);
      return undefined;
    case 'aiHover':
      await agent.aiHover(locate, opts);
      return undefined;
    case 'aiRightClick':
      await agent.aiRightClick(locate, opts);
      return undefined;
    case 'aiDoubleClick':
      await agent.aiDoubleClick(locate, opts);
      return undefined;
    case 'aiClearInput':
      await agent.aiClearInput(locate, opts);
      return undefined;
    case 'aiInput':
      await agent.aiInput(locate, { ...opts, value: str(p.value) });
      return undefined;
    case 'aiKeyboardPress':
      await agent.aiKeyboardPress(str(p.locate) || undefined, { ...opts, keyName: str(p.key) });
      return undefined;
    case 'aiAssert':
      await agent.aiAssert(str(p.assertion) || intent, undefined, opts);
      return undefined;
    case 'aiWaitFor':
      await agent.aiWaitFor(str(p.condition) || intent, opts);
      return undefined;
    case 'aiQuery':
      return agent.aiQuery(str(p.demand) || intent, opts);
    case 'aiBoolean':
      return agent.aiBoolean(str(p.prompt) || intent, opts);
    case 'aiNumber':
      return agent.aiNumber(str(p.prompt) || intent, opts);
    case 'aiString':
      return agent.aiString(str(p.prompt) || intent, opts);
    case 'aiAsk':
      return agent.aiAsk(str(p.question) || intent, opts);
    case 'aiLocate':
      return agent.aiLocate(locate, opts);
    case 'aiScroll':
      // 滚动参数形态多样，统一交给意图驱动 aiAct 规划（稳健）
      await agent.aiAct(intent || `在${str(p.locate) || '页面'}滚动`, opts);
      return undefined;
    case 'aiAct':
    default:
      await agent.aiAct(intent || str(p.text), opts);
      return undefined;
  }
}

/** 是否文件三件套（由 YamlRunner 自定义文件步骤处理）。 */
export function isFileOp(step: StepInput): boolean {
  const op = resolveOpType(step);
  return op === 'uploadFile' || op === 'downloadFile' || op === 'assertFile';
}

/** 提取类 opType（结果写 runtime 作用域）。 */
const EXTRACT_OPS = new Set(['aiQuery', 'aiBoolean', 'aiNumber', 'aiString', 'aiAsk', 'aiLocate']);
export function isExtractOp(step: StepInput): boolean {
  return EXTRACT_OPS.has(resolveOpType(step));
}

/**
 * 逐步动态渲染：用执行期累积的 runtime 作用域解析步骤 intent/params 中的 ${runtime.*}。
 * 静态 ${case.*}/${env.*} 已在 worker 入口一次性渲染；runtime 须每步执行前实时解析（提取步产出后才能引用）。
 */
export function renderStepWithRuntime(step: StepInput, runtime: Record<string, string>): StepInput {
  return {
    ...step,
    intent: step.intent ? render(step.intent, runtime) : step.intent,
    params: step.params ? (renderValue(step.params, runtime) as Record<string, unknown>) : step.params,
  };
}

/** 把提取步结果写入 runtime 作用域（output 归一为 runtime.X 键）。非提取步或无 output 不写。 */
export function recordRuntimeOutput(runtime: Record<string, string>, step: StepInput, result: unknown): void {
  if (!isExtractOp(step) || !step.output) return;
  const key = step.output.startsWith('runtime.') ? step.output : `runtime.${step.output}`;
  runtime[key] = result == null ? '' : (typeof result === 'object' ? JSON.stringify(result) : String(result));
}