import yaml from 'js-yaml';
import path from 'node:path';
import fs from 'node:fs/promises';
import { logger } from '../utils/logger.js';
import { hasDynamicContent, stripDynamicTag } from '../utils/dynamic-content.js';
import { takeDumpCollector } from './dump-collector.js';
import type { RecordableStep } from './types.js';
import { names, scan, type Params } from '../core/placeholder.js';

/**
 * 录制器：NLP/YAML 执行成功后，把执行过程翻译为可重放的 Playwright TS 脚本。
 *
 * 数据源（双保险）：
 *   1. Midscene locate 缓存（midscene_run/cache/{caseId}.cache.yaml）：
 *      type:'plan' 条目 yamlWorkflow = 步骤骨架（动作+值+locate 语义）；
 *      type:'locate' 条目 cache.xpaths = 每步命中元素的 XPath（含文本谓词）。
 *   2. DumpCollector（onDumpUpdate 实时钩子）：执行期间收集的 prompt → xpath 命中。
 *
 * 翻译规则（见 openspec/changes/playwright-code-execution/design.md §2.3 动作映射表）：
 *   可确定性翻译的步骤 → stp 包装调用（selector 链 + 语义注释兜底）；
 *   复杂断言 / aiWaitFor / [动态] 步骤 / 无定位信息的步骤 → @ai 步骤（执行时走 Midscene）。
 * 登录阶段不录制（执行时由登录方式独立完成，登录凭据不进脚本）。
 */

const MAX_SELECTORS = 3;

/** Midscene YAML flow item 中的动作键（locate/value/cacheable 等为附属键） */
const ACTION_KEYS = new Set([
  'ai', 'aiAct', 'aiAction', 'aiTap', 'aiRightClick', 'aiDoubleClick', 'aiHover',
  'aiInput', 'aiClearInput', 'aiScroll', 'aiKeyboardPress', 'aiAssert', 'aiWaitFor',
  'aiQuery', 'Sleep', 'sleep', 'javascript', 'goto',
]);

export interface ScriptGenInput {
  executionId: string;
  caseId: string;
  caseName?: string;
  mode: 'NLP' | 'YAML';
  /** 渲染后的 NLP / YAML（plan 缓存 prompt 即渲染后文本） */
  nlp?: string;
  yamlScript?: string;
  targetUrl?: string;
  /** 原始（未渲染）NLP / YAML：用于判断每个步骤含哪些占位符，做"值→占位符"反向还原 */
  rawNlp?: string;
  rawYamlScript?: string;
  /** 本次执行使用的缓存 id（分片时为 caseId__{cacheKey}）；缺省用 caseId */
  cacheId?: string;
  /** 本次执行的参数值表 */
  params?: Record<string, string>;
  /** 原始（未渲染）targetUrl：goto 语句中的参数值反向还原 */
  rawTargetUrl?: string;
}

/** 单个步骤可还原的候选：占位符名 → 本次参数值 */
type ParamCandidates = Record<string, string>;

/** 占位符被渲染后在渲染文本中的区间（由 原文↔渲染文 逐 token 对齐得出，非模糊匹配） */
interface ParamSpan {
  start: number;
  end: number;
  name: string;
}

const placeholderText = (name: string): string => '$' + '{' + name + '}';

/**
 * 对齐 原文 与 渲染文：按原文 token 顺序在渲染文中逐段核对（文本段字面相等、
 * 占位符段后随其参数值 / 未解析时为原样占位符）。任一段对不上即整体失败（返回 null）。
 */
function alignSpans(raw: string, rendered: string, params: Params): ParamSpan[] | null {
  const spans: ParamSpan[] = [];
  let pos = 0;
  for (const t of scan(raw)) {
    if (t.type === 'placeholder' && t.name !== null) {
      const v = params[t.name];
      if (typeof v === 'string' && v.length > 0) {
        if (!rendered.startsWith(v, pos)) return null;
        spans.push({ start: pos, end: pos + v.length, name: t.name });
        pos += v.length;
        continue;
      }
    }
    const piece = t.type === 'escape' && t.name !== null ? placeholderText(t.name) : t.text;
    if (!rendered.startsWith(piece, pos)) return null;
    pos += piece.length;
  }
  return pos === rendered.length ? spans : null;
}

/**
 * 反向还原步骤的某个字段（value / file / semantic / comment）：
 *   1. 字段整体等于参数值 -> `${name}`；
 *   2. 字段在"渲染文"中出现，且该出现处完整覆盖了若干占位符区间 -> 仅这些区间替换为 `${name}`
 *      （AI 改写过、在渲染文中找不到出处的值不还原，保持本次值）。
 * @returns 还原后的文本；无法还原返回 null
 */
export function restoreParamText(raw: string, rendered: string, field: string, params: Params): string | null {
  if (!field || !raw || !rendered) return null;
  for (const [name, value] of Object.entries(params)) {
    if (value && field.trim() === value.trim()) return placeholderText(name);
  }
  const spans = alignSpans(raw, rendered, params);
  if (!spans) return null;
  for (let at = rendered.indexOf(field); at >= 0; at = rendered.indexOf(field, at + 1)) {
    const end = at + field.length;
    const inner = spans.filter((s) => s.start >= at && s.end <= end);
    const partial = spans.some((s) => s.start < end && s.end > at && !inner.includes(s));
    if (inner.length === 0 || partial) continue;
    let out = '';
    let cursor = at;
    for (const s of inner) {
      out += rendered.slice(cursor, s.start) + placeholderText(s.name);
      cursor = s.end;
    }
    return out + rendered.slice(cursor, end);
  }
  return null;
}

export class CodeRecorder {
  /**
   * 生成录制脚本；无法生成（无步骤/无缓存/解析失败）时返回 null，不影响执行主流程。
   */
  async generateScript(input: ScriptGenInput): Promise<string | null> {
    try {
      const { locateMap, planMap } = await this.loadCacheSources(input.cacheId ?? input.caseId);
      const collector = takeDumpCollector(input.executionId);
      if (collector) {
        // 等待在途 DOM 反查探测完成（超时兜底），合并升级 selector（优先于缓存 xpath）
        await collector.settle();
        for (const [prompt, sels] of collector.snapshot()) {
          const old = locateMap.get(prompt) ?? [];
          const merged = [...sels, ...old.filter((s) => !sels.includes(s))];
          locateMap.set(prompt, merged);
        }
      }

      const hasParams = !!input.params && Object.keys(input.params).length > 0;
      const steps = input.mode === 'YAML'
        ? this.stepsFromYaml(input.yamlScript, hasParams ? input.rawYamlScript : undefined, input.params)
        : this.stepsFromNlp(input.nlp, planMap, hasParams ? input.rawNlp : undefined, input.params);

      if (steps.length === 0) {
        logger.info({ caseId: input.caseId }, '录制器：无可录制步骤，跳过脚本生成');
        return null;
      }

      // Midscene plan 缓存的 aiInput 不携带 locate（语义：输入到上一步 aiTap 聚焦的元素），
      // 需与上一步配对继承 locate，否则空语义无法定位也无法兜底
      const pairedSteps = this.pairInputSteps(steps);

      // 合并"点击聚焦 + 输入"两步为单条 fill（fill 自带定位，无需前置 click），
      // 生成的代码与 Playwright codegen 的可读性对齐
      const mergedSteps = this.mergeClickFill(pairedSteps);

      const script = this.emit(input, mergedSteps, locateMap);
      const upgraded = Array.from(locateMap.values())
        .filter((sels) => sels.length > 0 && !sels[0].startsWith('xpath=')).length;
      logger.info({ caseId: input.caseId, executionId: input.executionId, steps: mergedSteps.length, upgradedSelectors: upgraded },
        '录制器：已生成 Playwright 脚本');
      return script;
    } catch (err) {
      logger.warn({ caseId: input.caseId, err }, '录制器：脚本生成失败（忽略，不影响执行结果）');
      return null;
    }
  }

  // ── 数据源加载 ─────────────────────────────────────────────

  private async loadCacheSources(cacheId: string): Promise<{
    locateMap: Map<string, string[]>;
    planMap: Map<string, Array<Record<string, unknown>>>;
  }> {
    const locateMap = new Map<string, string[]>();
    const planMap = new Map<string, Array<Record<string, unknown>>>();
    const cacheFile = path.resolve('midscene_run/cache', `${cacheId}.cache.yaml`);
    const raw = await fs.readFile(cacheFile, 'utf8').catch(() => null);
    if (!raw) return { locateMap, planMap };

    const doc = yaml.load(raw) as Record<string, any> | null;
    for (const entry of doc?.caches ?? []) {
      if (!entry || typeof entry !== 'object') continue;
      if (entry.type === 'locate') {
        const prompt = String(entry.prompt ?? '').trim();
        if (!prompt) continue;
        // 新格式 cache.xpaths；旧格式顶层 xpaths（已废弃但兼容）
        const xpaths: unknown[] = entry.cache?.xpaths ?? entry.xpaths ?? [];
        for (const x of xpaths) {
          if (typeof x === 'string' && x.trim()) this.addCandidate(locateMap, prompt, `xpath=${x}`);
        }
      } else if (entry.type === 'plan') {
        const prompt = String(entry.prompt ?? '').trim();
        const flow = this.parseWorkflowFlow(entry.yamlWorkflow);
        if (prompt && flow.length) planMap.set(prompt, flow);
      }
    }
    return { locateMap, planMap };
  }

  /** 存入候选 selector（已是可直接传 page.locator 的最终形态：升级 selector 原样、xpath 带 xpath= 前缀） */
  private addCandidate(locateMap: Map<string, string[]>, prompt: string, sel: string): void {
    const list = locateMap.get(prompt) ?? [];
    if (!list.includes(sel)) list.push(sel);
    locateMap.set(prompt, list);
  }

  /** 解析 plan 缓存的 yamlWorkflow（YAML 字符串，tasks[].flow 结构） */
  private parseWorkflowFlow(yamlWorkflow: unknown): Array<Record<string, unknown>> {
    if (typeof yamlWorkflow !== 'string' || !yamlWorkflow.trim()) return [];
    try {
      const doc = yaml.load(yamlWorkflow) as Record<string, any> | null;
      const flow: Array<Record<string, unknown>> = [];
      for (const task of doc?.tasks ?? []) {
        if (Array.isArray(task?.flow)) flow.push(...task.flow);
      }
      return flow.filter((it) => it && typeof it === 'object');
    } catch {
      return [];
    }
  }

  // ── 步骤骨架构建 ───────────────────────────────────────────

  /**
   * YAML 模式：解析下发执行机的 YAML tasks flow。
   * @param rawYamlScript 原始 YAML：按 tasks/flow 同序取每个 flow item 的占位符作为还原候选
   */
  private stepsFromYaml(yamlScript?: string, rawYamlScript?: string, params?: Record<string, string>): RecordableStep[] {
    if (!yamlScript?.trim()) return [];
    let doc: Record<string, any> | null;
    try {
      doc = yaml.load(yamlScript) as Record<string, any> | null;
    } catch {
      return [];
    }
    const rawDoc = rawYamlScript ? this.safeLoad(rawYamlScript) : null;
    const steps: RecordableStep[] = [];
    for (let ti = 0; ti < (doc?.tasks ?? []).length; ti++) {
      for (let fi = 0; fi < (doc?.tasks?.[ti]?.flow ?? []).length; fi++) {
        const item = doc?.tasks?.[ti]?.flow?.[fi];
        const rawItem = rawDoc?.tasks?.[ti]?.flow?.[fi];
        if (!item) continue;
        const candidates = rawItem ? this.candidatesForText(JSON.stringify(rawItem), params) : undefined;
        const step = this.stepFromFlowItem(item, rawItem, candidates);
        if (step) steps.push(step);
      }
    }
    return steps;
  }

  private safeLoad(text: string): Record<string, any> | null {
    try {
      return yaml.load(text) as Record<string, any> | null;
    } catch {
      return null;
    }
  }

  // ── 占位符反向还原 ─────────────────────────────────────────

  /** 文本中的占位符 → 本次参数值（值存在的才进入候选；空值不参与还原） */
  private candidatesForText(text: string | undefined, params?: Record<string, string>): ParamCandidates | undefined {
    if (!text || !params) return undefined;
    const out: ParamCandidates = {};
    for (const name of names(text)) {
      const v = params[name];
      if (typeof v === 'string' && v.length > 0) out[name] = v;
    }
    return Object.keys(out).length > 0 ? out : undefined;
  }

  /**
   * 步骤字段占位符反向还原（value / file / semantic / comment）。
   * locate 仅用于查 locate 缓存（键为渲染后的 prompt），保持渲染值不还原。
   * 对齐文本：NLP 为该行 原文↔渲染文，YAML 为 flow item 的 JSON 文本。
   * @returns 是否发生了还原；带 value 的步骤其 value 是否已还原
   */
  private restoreStep(
    step: RecordableStep,
    rawText: string,
    renderedText: string,
    candidates?: ParamCandidates,
  ): { any: boolean; value: boolean } {
    if (!candidates) return { any: false, value: false };
    let any = false;
    let value = false;
    for (const field of ['value', 'file', 'semantic', 'comment'] as const) {
      const cur = step[field];
      if (typeof cur !== 'string' || cur.trim().length === 0) continue;
      const out = restoreParamText(rawText, renderedText, cur, candidates);
      if (out === null) continue;
      step[field] = out;
      any = true;
      if (field === 'value' || field === 'file') value = true;
    }
    return { any, value };
  }

  /** 还原后仍需告警的条件：带输入值的步骤值未还原，或无输入值的步骤完全没有还原 */
  private needRestoreWarn(step: RecordableStep, restored: { any: boolean; value: boolean }): boolean {
    const hasValue = (typeof step.value === 'string' && step.value.trim().length > 0)
      || (typeof step.file === 'string' && step.file.trim().length > 0);
    return hasValue ? !restored.value : !restored.any;
  }

  /**
   * NLP 模式：逐行取 plan 缓存的规划步骤；未命中缓存/动态行 → @ai 步骤。
   * @param rawNlp 原始 NLP：与渲染后 nlp 同样按行切分，第 i 行的占位符即该行步骤的还原候选
   */
  private stepsFromNlp(
    nlp: string | undefined,
    planMap: Map<string, Array<Record<string, unknown>>>,
    rawNlp?: string,
    params?: Record<string, string>,
  ): RecordableStep[] {
    if (!nlp?.trim()) return [];
    const steps: RecordableStep[] = [];
    const lines = nlp.split('\n').map((l) => l.trim()).filter(Boolean);
    const rawLines = rawNlp?.split('\n').map((l) => l.trim()).filter(Boolean) ?? [];
    for (let i = 0; i < lines.length; i++) {
      const rawLine = lines[i];
      const dynamic = hasDynamicContent(rawLine);
      const line = stripDynamicTag(rawLine);
      // 对齐用原文：去掉 [动态] 标记后与 line 同构
      const rawLineForAlign = stripDynamicTag(rawLines[i] ?? '').trim();
      const candidates = this.candidatesForText(rawLines[i], params);
      let restored = { any: false, value: false };

      // NLP 行级自定义文件步骤（与 yaml-runner tryCustomFileStep 的识别规则一致）
      const fileStep = this.nlpLineToFileStep(line, dynamic);
      if (fileStep) {
        restored = this.restoreStep(fileStep, rawLineForAlign, line, candidates);
        steps.push(fileStep);
      } else if (dynamic) {
        const step: RecordableStep = { action: 'ai', semantic: line, dynamic: true };
        restored = this.restoreStep(step, rawLineForAlign, line, candidates);
        steps.push(step);
      } else {
        const planned = planMap.get(line);
        if (planned?.length) {
          for (const item of planned) {
            const step = this.buildStepFromFlowItem(item);
            if (step) {
              const r = this.restoreStep(step, rawLineForAlign, line, candidates);
              restored = { any: restored.any || r.any, value: restored.value || r.value };
              steps.push(step);
            }
          }
        } else {
          const step: RecordableStep = { action: 'ai', semantic: line };
          restored = this.restoreStep(step, rawLineForAlign, line, candidates);
          steps.push(step);
        }
      }
      if (candidates && this.needRestoreWarn(steps[steps.length - 1], restored)) {
        logger.warn({ line: line.slice(0, 60), names: Object.keys(candidates) }, '录制器：该步骤的参数值未能还原为占位符（CODE 模式将固化本次值）');
      }
    }
    return steps;
  }

  /** NLP 行 → 自定义文件步骤（上传/下载/断言文件） */
  private nlpLineToFileStep(line: string, dynamic: boolean): RecordableStep | null {
    const uploadMatch = line.match(/上传文件[：:\s]+['"]?([^\s，,'"]+)['"]?/);
    if (uploadMatch) {
      return { action: 'uploadFile', semantic: line, file: uploadMatch[1], dynamic };
    }
    if (/^下载|点击下载|下载文件/.test(line)) {
      return { action: 'downloadFile', semantic: line, dynamic };
    }
    if (/(断言|验证).{0,8}文件/.test(line)) {
      return { action: 'assertFile', semantic: line, dynamic };
    }
    return null;
  }

  /** 单个 flow item → RecordableStep（含占位符反向还原：以 原始 item ↔ 渲染 item 的 JSON 文本对齐） */
  private stepFromFlowItem(
    item: Record<string, any>,
    rawItem: Record<string, any> | undefined,
    candidates?: ParamCandidates,
  ): RecordableStep | null {
    const step = this.buildStepFromFlowItem(item);
    if (step && candidates && rawItem && typeof rawItem === 'object') {
      this.restoreStep(step, JSON.stringify(rawItem), JSON.stringify(item), candidates);
    }
    return step;
  }

  private buildStepFromFlowItem(item: Record<string, any>): RecordableStep | null {
    if (!item || typeof item !== 'object') return null;

    // 自定义文件步骤
    if ('uploadFile' in item) {
      return { action: 'uploadFile', semantic: String(item.uploadFile ?? ''), file: String(item.file ?? '') };
    }
    if ('downloadFile' in item) {
      return { action: 'downloadFile', semantic: String(item.downloadFile ?? ''), file: item.file ? String(item.file) : undefined };
    }
    if ('assertFile' in item) {
      return {
        action: 'assertFile', semantic: String(item.assertFile ?? ''),
        file: item.file ? String(item.file) : undefined,
        value: item.contains ? String(item.contains) : undefined,
        comment: item.titleContains ? `文件名包含 ${item.titleContains}` : undefined,
      };
    }

    const actionKey = Object.keys(item).find((k) => ACTION_KEYS.has(k));
    if (!actionKey) return null;

    const instruction = item[actionKey] == null ? '' : String(item[actionKey]);
    const locate = typeof item.locate === 'string' && item.locate.trim() ? item.locate.trim() : undefined;
    const semantic = locate || instruction;

    switch (actionKey) {
      case 'aiTap':
        return { action: 'click', semantic, locate, comment: instruction !== semantic ? instruction : undefined };
      case 'aiDoubleClick':
        return { action: 'dblclick', semantic, locate, comment: instruction !== semantic ? instruction : undefined };
      case 'aiHover':
        return { action: 'hover', semantic, locate };
      case 'aiInput':
        return { action: 'fill', semantic, locate, value: item.value == null ? '' : String(item.value) };
      case 'aiClearInput':
        return { action: 'fill', semantic, locate, value: '', comment: '清空输入框' };
      case 'aiKeyboardPress':
        return { action: 'keyboard', semantic: `按键 ${item.keyName ?? ''}`, value: String(item.keyName ?? '') };
      case 'Sleep':
      case 'sleep':
        return { action: 'sleep', semantic: `等待 ${item.timeMs ?? 0}ms`, value: String(item.timeMs ?? 0) };
      case 'aiAssert':
        return { action: 'assert', semantic: instruction };
      case 'aiWaitFor':
        return { action: 'waitfor', semantic: instruction };
      case 'javascript':
        return { action: 'evaluate', semantic: instruction.slice(0, 60), value: instruction };
      case 'goto':
        return null; // 页面导航由 runner 的 targetUrl 统一处理（stp.goto）
      default:
        // ai / aiAct / aiAction / aiRightClick / aiScroll / aiQuery 等 → @ai
        return { action: 'ai', semantic: instruction || locate || '' };
    }
  }

  // ── 代码生成 ───────────────────────────────────────────────

  /**
   * aiInput 配对：Midscene plan 缓存中输入步骤不携带 locate（承接上一步点击聚焦的元素），
   * 此处继承上一步的 locate 作为定位与兜底语义；无上文定位时由 emit 降级为 keyboard.type。
   */
  private pairInputSteps(steps: RecordableStep[]): RecordableStep[] {
    let prevLocate: string | undefined;
    return steps.map((step) => {
      let s = step;
      if (s.action === 'fill' && !s.locate && !s.semantic) {
        if (prevLocate) {
          s = { ...s, locate: prevLocate, semantic: prevLocate, comment: '输入目标承接上一步点击的元素' };
        }
        // 无上文定位：保持空语义，emit 时降级为 page.keyboard.type
      }
      if (s.locate) prevLocate = s.locate;
      return s;
    });
  }

  /**
   * 合并"点击聚焦 + 输入"步骤对：click(x) 紧跟 fill 且 locate 相同 → 合并为单条 fill
   * （fill 本身就先定位元素再输入，无需前置 click），生成代码与 codegen 的
   * fill 形态对齐，行数与可读性显著改善。
   */
  private mergeClickFill(steps: RecordableStep[]): RecordableStep[] {
    const out: RecordableStep[] = [];
    for (const step of steps) {
      const prev = out[out.length - 1];
      if (
        step.action === 'fill'
        && step.locate
        && prev
        && prev.action === 'click'
        && prev.locate === step.locate
      ) {
        // 吸收前一步 click（保留其原始指令注释），fill 定位能力覆盖聚焦
        out[out.length - 1] = { ...step, comment: prev.comment ?? step.comment };
        continue;
      }
      out.push(step);
    }
    return out;
  }

  private emit(input: ScriptGenInput, steps: RecordableStep[], locateMap: Map<string, string[]>): string {
    const q = (s: string) => JSON.stringify(String(s ?? ''));
    const lines: string[] = [];

    lines.push('// STP 自动录制脚本（由 Midscene 执行过程翻译生成，可直接切 CODE 模式重放）');
    lines.push(`// 用例: ${input.caseName || input.caseId}  |  源执行: ${input.executionId}  |  录制时间: ${new Date().toISOString()}`);
    lines.push('// 说明：登录阶段不录制（执行时由用例绑定的登录方式完成，本脚本不含登录凭据）；');
    lines.push('//       stp 上下文由执行机注入——元素定位失败时以本步骤语义为 prompt 由 Midscene AI 兜底。');
    // 注意：注释里不要写出 "$" 紧跟 "{参数名}" 的完整写法——平台会把注释里的示例也当成用例引用的参数
    lines.push('//       脚本中参数位置用「美元符号 + 花括号包住参数名」表示，CODE 模式执行时由执行机按当前环境的参数值替换。');
    lines.push('async function run(stp) {');
    lines.push('  const page = stp.page;');

    const gotoUrl = this.restoreUrl(input);
    if (gotoUrl) {
      lines.push(`  await stp.goto(page, ${q(gotoUrl)}); // 打开业务目标页（已处于该页时自动跳过）`);
    }

    for (const step of steps) {
      // 无定位也无语义的步骤（fill 除外，其可降级为 keyboard.type）无法翻译，跳过并留注释
      if (!step.semantic && step.action !== 'fill') {
        lines.push('  // [跳过] 该步骤无定位与语义信息，无法翻译（原执行中可能为空动作）');
        continue;
      }
      lines.push(...this.emitStep(step, locateMap, q));
    }

    lines.push('}');
    return lines.join('\n');
  }

  /** goto 地址反向还原：原文与渲染文可逐段对齐时用原文（含占位符），否则用渲染后地址 */
  private restoreUrl(input: ScriptGenInput): string | undefined {
    if (!input.targetUrl) return undefined;
    const candidates = this.candidatesForText(input.rawTargetUrl, input.params);
    if (!candidates || !input.rawTargetUrl) return input.targetUrl;
    return restoreParamText(input.rawTargetUrl, input.targetUrl, input.targetUrl, candidates) ?? input.targetUrl;
  }

  private emitStep(step: RecordableStep, locateMap: Map<string, string[]>, q: (s: string) => string): string[] {
    const sels = this.selectorsFor(step.locate, locateMap);
    const selArg = `[${sels.map(q).join(', ')}]`;
    const comment = step.comment ? ` // ${step.comment}` : '';

    switch (step.action) {
      case 'click':
        return [`  await stp.click(page, ${selArg}, ${q(step.semantic)});${comment}`];
      case 'dblclick':
        return [`  await stp.dblclick(page, ${selArg}, ${q(step.semantic)});${comment}`];
      case 'hover':
        return [`  await stp.hover(page, ${selArg}, ${q(step.semantic)});${comment}`];
      case 'fill':
        if (!step.semantic) {
          // 无定位语义（且无上文可配对）：承接上一步聚焦的元素，直接键入
          return [`  await page.keyboard.type(${q(step.value ?? '')}); // 键入内容（承接上一步聚焦的输入框）`];
        }
        return [`  await stp.fill(page, ${selArg}, ${q(step.semantic)}, ${q(step.value ?? '')});${comment}`];
      case 'keyboard':
        return [`  await stp.keyboard(page, ${q(step.value ?? '')}, ${q(step.semantic)});`];
      case 'sleep': {
        const ms = Number(step.value);
        if (Number.isFinite(ms) && ms > 0) {
          return [`  await page.waitForTimeout(${ms}); // ${step.semantic}`];
        }
        return [`  await stp.ai(page, ${q(step.semantic)}); // @ai sleep 参数异常，走 Midscene`];
      }
      case 'assert':
        return [`  await stp.aiAssert(page, ${q(step.semantic)}); // @ai 语义断言，执行时走 Midscene`];
      case 'waitfor':
        return [`  await stp.aiWaitFor(page, ${q(step.semantic)}); // @ai 等待条件，执行时走 Midscene`];
      case 'ai':
        return [
          `  await stp.ai(page, ${q(step.semantic)});${step.dynamic ? ' // @ai 动态步骤（值不固化，执行时由 Midscene 现场识别）' : ' // @ai 步骤，执行时走 Midscene'}`,
        ];
      case 'uploadFile':
        return [`  await stp.upload(page, ${selArg}, ${q(step.semantic)}, ${q(step.file ?? '')});${comment}`];
      case 'downloadFile':
        return [
          `  await stp.download(page, ${selArg}, ${q(step.semantic)}${step.file ? `, ${q(step.file)}` : ''});${comment}`,
        ];
      case 'assertFile':
        return [
          `  await stp.assertFile(${q(step.semantic)}${step.file ? `, ${q(step.file)}` : ''}${step.value ? `, ${q(step.value)}` : ''}); // @ai 文件断言（执行机解析目标文件与断言内容）`,
        ];
      case 'evaluate':
        return [`  await stp.evaluate(page, ${JSON.stringify(step.value ?? '')}, ${q(step.semantic)});`];
      default:
        return [`  await stp.ai(page, ${q(step.semantic)}); // @ai 未知动作类型，走 Midscene`];
    }
  }

  /**
   * locate 语义 → selector 链（优先级：DOM 反查升级 selector > 缓存 xpath 兜底；
   * 去重后最多保留 3 条候选，全部失败时由 Midscene AI 以语义兜底）
   */
  private selectorsFor(locate: string | undefined, locateMap: Map<string, string[]>): string[] {
    if (!locate) return [];
    return (locateMap.get(locate) ?? []).slice(0, MAX_SELECTORS);
  }
}
