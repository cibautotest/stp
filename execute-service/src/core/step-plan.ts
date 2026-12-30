import yaml from 'js-yaml';
import type { LoginMethodPayload, StepInput } from '../models/test-case.js';
import { stripDynamicTag } from '../utils/dynamic-content.js';

/** 步骤阶段：登录阶段 / 业务阶段 */
export type StepPhase = 'login' | 'business';

/** 上报给平台的步骤计划项（index 从 1 开始） */
export interface StepPlanItem {
  index: number;
  label: string;
  phase: StepPhase;
}

/** 登录流程单步（构建登录 YAML 与逐步执行共用） */
export interface LoginFlowStep {
  label: string;
  taskName: string;
  /** 单个 flow 动作项；legacy 登录 YAML 非标准结构时为 undefined，整段执行 */
  flowItem?: Record<string, unknown>;
}

export interface LoginPlan {
  steps: LoginFlowStep[];
  /** 非标准登录 YAML（无 tasks）时的整段 YAML 文本 */
  legacyYaml?: string;
}

/** 一次执行的完整步骤计划 */
export interface StepPlan {
  steps: StepPlanItem[];
  /** 登录步骤数量（业务步骤序号 = loginCount + i + 1） */
  loginCount: number;
  /** 业务步骤起始偏移（= loginCount） */
  businessOffset: number;
  /** CODE 模式：脚本源码行号（1-based） → 步骤序号 */
  codeStepsByLine: Record<number, number>;
}

export type StepPlanMode = 'NLP' | 'YAML' | 'CODE';

export interface StepPlanInput {
  mode: StepPlanMode;
  nlp?: string;
  yamlScript?: string;
  script?: string;
  loginMethod?: LoginMethodPayload | null;
  /** NLP 模式目标地址（用于识别“打开页面”步骤 0） */
  targetUrl?: string | null;
  /** 统一步骤列表（NLP 模式结构化增强）：有值时按步骤名/意图生成计划标签 */
  steps?: StepInput[] | null;
}

/** NLP 模式“打开页面”前置步骤序号（业务步骤仍从 1 开始） */
export const OPEN_PAGE_STEP_INDEX = 0;
export const OPEN_PAGE_STEP_LABEL = '打开页面';

/** NLP 模式是否会先打开页面：有登录阶段看登录地址，免登录看目标地址 */
export function hasOpenPageStep(input: Pick<StepPlanInput, 'mode' | 'targetUrl' | 'loginMethod'>): boolean {
  if (input.mode !== 'NLP') return false;
  if (hasLoginStage(input.loginMethod)) {
    return !!(input.loginMethod?.loginUrl && input.loginMethod.loginUrl.trim());
  }
  return !!(input.targetUrl && input.targetUrl.trim());
}

const LOGIN_TASK_NAME = '登录';
/** 登录流程动作项描述（不含密码/账号值，避免凭据泄露到步骤文案） */
const LOGIN_FLOW_LABELS: Array<[string, (item: Record<string, unknown>) => string]> = [
  ['aiTap', (i) => `点击：${String(i.locate || i.aiTap || '')}`.trim()],
  ['aiDoubleClick', (i) => `双击：${String(i.locate || i.aiDoubleClick || '')}`.trim()],
  ['aiRightClick', (i) => `右键：${String(i.locate || i.aiRightClick || '')}`.trim()],
  ['aiHover', (i) => `悬停：${String(i.locate || i.aiHover || '')}`.trim()],
  ['aiInput', (i) => `输入：${String(i.locate || '输入框')}`],
  ['aiAct', (i) => String(i.aiAct ?? '登录步骤')],
  ['aiAssert', (i) => `断言：${String(i.aiAssert ?? '')}`],
  ['aiWaitFor', (i) => `等待：${String(i.aiWaitFor ?? '')}`],
  ['aiKeyboardPress', (i) => `按键：${String(i.aiKeyboardPress ?? '')}`],
  ['aiScroll', (i) => `滚动：${String(i.locate || i.aiScroll || '')}`.trim()],
  ['sleep', (i) => `等待 ${String(i.sleep ?? '')}ms`],
];

/** 描述登录 YAML 的单个 flow 动作（用于步骤文案，不输出输入值） */
export function describeLoginFlowItem(item: unknown): string {
  if (!item || typeof item !== 'object') return '登录步骤';
  const record = item as Record<string, unknown>;
  for (const [key, desc] of LOGIN_FLOW_LABELS) {
    if (record[key] !== undefined && record[key] !== null) return desc(record);
  }
  const firstKey = Object.keys(record)[0];
  return firstKey ? `登录步骤：${firstKey}` : '登录步骤';
}

/**
 * 构建登录阶段流程步骤。
 * 与既有 buildLoginYaml 模板顺序完全一致：
 * 输入账号 → 输入密码 → stepsNlp 每行（[动态] 前缀标 cacheable:false）→ 点击登录按钮 → 等待登录完成。
 * 自定义 yamlScript 含 tasks 时按 flow 拆分；非标准结构退化为整段执行（legacyYaml）。
 */
export function buildLoginPlan(lm: LoginMethodPayload): LoginPlan {
  if (lm.yamlScript && lm.yamlScript.trim()) {
    try {
      const doc = yaml.load(lm.yamlScript) as any;
      if (doc?.tasks && Array.isArray(doc.tasks)) {
        const steps: LoginFlowStep[] = [];
        for (const task of doc.tasks) {
          const taskName = String(task?.name || LOGIN_TASK_NAME);
          const flow = Array.isArray(task?.flow) ? task.flow : [];
          for (const flowItem of flow) {
            steps.push({ taskName, flowItem: flowItem as Record<string, unknown>, label: describeLoginFlowItem(flowItem) });
          }
        }
        if (steps.length > 0) return { steps };
      }
    } catch {
      // 非标准/不可解析：保持 legacy 整段执行
    }
    return { steps: [{ taskName: LOGIN_TASK_NAME, label: '登录流程' }], legacyYaml: lm.yamlScript };
  }

  const steps: LoginFlowStep[] = [];
  steps.push({
    taskName: LOGIN_TASK_NAME,
    label: '输入账号',
    flowItem: { aiInput: lm.username ?? '', locate: '账号或用户名输入框' },
  });
  steps.push({
    taskName: LOGIN_TASK_NAME,
    label: '输入密码',
    flowItem: { aiInput: lm.password ?? '', locate: '密码输入框' },
  });
  if (lm.stepsNlp) {
    for (const raw of lm.stepsNlp.split('\n')) {
      const s = raw.trim();
      if (!s) continue;
      const dynamic = s.startsWith('[动态]');
      const text = dynamic ? s.slice(4).trim() : s;
      const flowItem: Record<string, unknown> = { aiAct: text };
      if (dynamic) flowItem.cacheable = false;
      steps.push({ taskName: LOGIN_TASK_NAME, flowItem, label: text });
    }
  }
  steps.push({
    taskName: LOGIN_TASK_NAME,
    label: '点击登录按钮',
    flowItem: { aiAct: '点击登录按钮，完成登录' },
  });
  steps.push({
    taskName: LOGIN_TASK_NAME,
    label: '等待登录完成',
    flowItem: { aiWaitFor: '登录已完成，页面已进入登录后的主界面' },
  });
  return { steps };
}

/** 登录方式是否启用登录阶段 */
export function hasLoginStage(lm: LoginMethodPayload | null | undefined): boolean {
  return !!(lm && lm.type && lm.type !== 'none');
}

/** NLP 业务步骤：按实际执行口径（stripDynamicTag + 去空行）每行一步 */
export function nlpStepLines(nlp: string | undefined): string[] {
  return (nlp || '').split('\n').map(stripDynamicTag).filter(Boolean);
}

/** YAML 业务步骤：每个 tasks[] 的 name 一步 */
export function yamlTaskLabels(yamlScript: string | undefined): string[] {
  if (!yamlScript || !yamlScript.trim()) return [];
  try {
    const doc = yaml.load(yamlScript) as any;
    const tasks = Array.isArray(doc?.tasks) ? doc.tasks : [];
    return tasks.map((task: any, i: number) => String(task?.name || `任务${i + 1}`));
  } catch {
    return [];
  }
}

/** CODE 动作代码行匹配：stp.*(...) / page.waitForTimeout(...) / page.keyboard.*(...) */
const CODE_ACTION_LINE_RE = /^\s*(?:await\s+)?(?:stp\.[A-Za-z_$][\w$]*|page\.(?:waitForTimeout|keyboard\.[A-Za-z_$][\w$]*))\s*\(/;

export function isCodeActionLine(line: string): boolean {
  return CODE_ACTION_LINE_RE.test(line);
}

/** CODE 步骤：动作调用代码行，返回步骤标签与行号 → 步骤序号映射（index 从 1 开始） */
export function codeActionSteps(script: string | undefined): { labels: string[]; byLine: Record<number, number> } {
  const labels: string[] = [];
  const byLine: Record<number, number> = {};
  const lines = (script || '').split('\n');
  for (let i = 0; i < lines.length; i++) {
    const line = lines[i];
    if (!isCodeActionLine(line)) continue;
    const label = line.trim();
    labels.push(label);
    byLine[i + 1] = labels.length; // 相对业务步骤的序号（1-based），构建计划时加偏移
  }
  return { labels, byLine };
}

/** 构建完整步骤计划（登录步骤在前，业务步骤在后；NLP 打开页面为独立步骤 0） */
export function buildStepPlan(input: StepPlanInput): StepPlan {
  const steps: StepPlanItem[] = [];
  if (hasOpenPageStep(input)) {
    steps.push({ index: OPEN_PAGE_STEP_INDEX, label: OPEN_PAGE_STEP_LABEL, phase: 'business' });
  }
  let loginCount = 0;
  if (hasLoginStage(input.loginMethod)) {
    const loginPlan = buildLoginPlan(input.loginMethod as LoginMethodPayload);
    for (const step of loginPlan.steps) {
      loginCount++;
      steps.push({ index: loginCount, label: step.label, phase: 'login' });
    }
  }
  const businessOffset = loginCount;
  const codeStepsByLine: Record<number, number> = {};

  // 业务步骤序号按登录偏移连续编号（不依赖 steps.length，避免“打开页面”步骤 0 造成序号偏移）
  let nextBusinessIndex = businessOffset + 1;
  const addStep = (label: string, phase: StepPhase) => {
    const index = nextBusinessIndex++;
    steps.push({ index, label: truncateText(label, 500) || `步骤 ${index}`, phase });
  };
  if (input.mode === 'NLP') {
    if (input.steps && input.steps.length) {
      for (const s of input.steps) addStep(s.name || s.intent || s.opType || s.type || '步骤', 'business');
    } else {
      for (const line of nlpStepLines(input.nlp)) addStep(line, 'business');
    }
  } else if (input.mode === 'YAML') {
    for (const label of yamlTaskLabels(input.yamlScript)) addStep(label, 'business');
  } else {
    const code = codeActionSteps(input.script);
    for (const label of code.labels) addStep(label, 'business');
    for (const [lineNo, relativeIndex] of Object.entries(code.byLine)) {
      codeStepsByLine[Number(lineNo)] = businessOffset + relativeIndex;
    }
  }
  return { steps, loginCount, businessOffset, codeStepsByLine };
}

/**
 * `new Function` 包装带来的行号偏移：
 * V8 自动生成 `function anonymous(...\n) {\n` 两行 + 源码前缀 `"use strict";\n` 一行，
 * 脚本源码第 1 行在调用栈中显示为第 4 行。
 */
export const CODE_COMPILE_LINE_OFFSET = 3;

/**
 * 从 Error.stack 解析调用方脚本源码行号（1-based）。
 * new Function 编译后的脚本帧形如 `at async <anonymous>:12:3`，减去包装前缀偏移即源码行号。
 */
export function parseCallerScriptLine(stack: string | undefined, offset = CODE_COMPILE_LINE_OFFSET): number | null {
  if (!stack) return null;
  for (const raw of stack.split('\n')) {
    const m = raw.match(/<anonymous>:(\d+):(\d+)/);
    if (m) {
      const compiledLine = Number(m[1]);
      if (!Number.isFinite(compiledLine)) continue;
      return compiledLine - offset;
    }
  }
  return null;
}

/** 截断提示文案（上报/存储长度约束） */
export function truncateText(text: string | undefined, max: number): string | undefined {
  if (text == null) return undefined;
  const s = String(text);
  return s.length > max ? `${s.slice(0, max - 1)}…` : s;
}

/** 错误对象 → 可读错误文案 */
export function errorMessageOf(err: unknown): string {
  if (err instanceof Error) return err.message || String(err);
  return String(err);
}
