import type { LoginMethodPayload } from '../models/test-case.js';

/**
 * 占位符渲染（执行引擎侧）。语法与规则见 openspec/changes/nested-variable-paths/design.md D3：
 * - 占位符 ${路径}，路径形如 贷款[1].主贷人.姓名（key 规则：禁 . [ ] ( ) " ' ` \ $ { }，允许中文/空格/全角括号）；
 * - $${路径} 为转义（输出字面量 ${路径}，不参与解析）；
 * - 宽松识别：凡 ${...}（内容 1~500 字符、不含 } 与换行）都抓出来，按平台下发的扁平表查表；
 *   查不到（路径不存在 / 越界 / 非叶子 / 语法非法）一律原样保留并记入 unresolved，不拦截执行；
 * - 单遍替换、不递归：替换进去的值不再扫描。
 * 平台侧对应实现：backend .../util/PlaceholderScanner.java，两边测试用例逐条对应。
 */

export type Params = Record<string, string>;

export type TokenType = 'text' | 'escape' | 'placeholder';

export interface Token {
  type: TokenType;
  /** 原文片段（转义 token 为 "$${路径}"，占位符 token 为 "${路径}"） */
  text: string;
  /** 占位符 / 转义 token 的路径；文本 token 为 null */
  name: string | null;
}

/** 内容上限 500（超长按普通文本处理） */
const PLACEHOLDER = /\$\$\{([^}\n]{1,500})\}|\$\{([^}\n]{1,500})\}/g;

/** 把文本切成 文本 / 转义 / 占位符 三类 token（顺序拼接等于原文） */
export function scan(text: string | null | undefined): Token[] {
  if (!text) return [];
  const tokens: Token[] = [];
  PLACEHOLDER.lastIndex = 0;
  let last = 0;
  let m: RegExpExecArray | null;
  while ((m = PLACEHOLDER.exec(text)) !== null) {
    if (m.index > last) tokens.push({ type: 'text', text: text.slice(last, m.index), name: null });
    if (m[1] !== undefined) {
      tokens.push({ type: 'escape', text: m[0], name: m[1] });
    } else {
      tokens.push({ type: 'placeholder', text: m[0], name: m[2] });
    }
    last = m.index + m[0].length;
  }
  if (last < text.length) tokens.push({ type: 'text', text: text.slice(last), name: null });
  return tokens;
}

/** 文本中未转义的占位符名称，去重并保持首次出现顺序 */
export function names(text: string | null | undefined): string[] {
  const out: string[] = [];
  for (const t of scan(text)) {
    if (t.type === 'placeholder' && t.name !== null && !out.includes(t.name)) out.push(t.name);
  }
  return out;
}

/** 文本是否含未转义的有效占位符 */
export function contains(text: string | null | undefined): boolean {
  return scan(text).some((t) => t.type === 'placeholder');
}

/**
 * 渲染：单遍、不递归。未解析的占位符原样保留。
 * 返回值与 ctx 共享同一个 unresolved 列表（由调用方提供以跨多个字段汇总）。
 */
export function render(text: string | null | undefined, params?: Params, unresolved?: string[]): string {
  if (!text) return '';
  const p = params ?? {};
  let changed = false;
  let out = '';
  for (const t of scan(text)) {
    if (t.type === 'escape') {
      out += `\${${t.name}}`;
      changed = true;
    } else if (t.type === 'placeholder') {
      const v = p[t.name as string];
      if (v !== undefined && v !== null) {
        out += v;
        changed = true;
      } else {
        out += t.text;
        if (unresolved && !unresolved.includes(t.name as string)) unresolved.push(t.name as string);
      }
    } else {
      out += t.text;
    }
  }
  return changed ? out : text;
}

/** 需要渲染的字段集合（与 QueueTask / TestCaseInput 的相关字段同构） */
export interface PlaceholderRenderable {
  nlp?: string | null;
  yamlScript?: string | null;
  script?: string | null;
  targetUrl?: string | null;
  loginMethod?: LoginMethodPayload | null;
  stepContexts?: Record<string, string> | null;
}

export interface RenderedInput {
  nlp: string;
  yamlScript: string;
  script: string;
  targetUrl?: string;
  loginMethod?: LoginMethodPayload;
  /** NLP 模式步骤上下文（逐个值渲染占位符；无上下文时为 undefined） */
  stepContexts?: Record<string, string>;
  /** 所有字段中未解析的占位符名（去重，保持顺序） */
  unresolved: string[];
}

/** 步骤上下文逐值渲染占位符（不改入参） */
function renderStepContexts(stepContexts: Record<string, string> | null | undefined, params: Params | undefined, unresolved: string[]): Record<string, string> | undefined {
  if (!stepContexts || typeof stepContexts !== 'object') return undefined;
  const out: Record<string, string> = {};
  let any = false;
  for (const [key, value] of Object.entries(stepContexts)) {
    if (typeof value !== 'string') continue;
    out[key] = render(value, params, unresolved);
    any = true;
  }
  return any ? out : undefined;
}

/**
 * 执行入口统一渲染：nlp / yamlScript / script / targetUrl + 登录方式五字段。
 * 不修改入参；未下发 params 时等价于原文（unresolved 列出所有占位符名）。
 */
export function renderTaskInput(input: PlaceholderRenderable, params?: Params): RenderedInput {
  const unresolved: string[] = [];
  const lm = input.loginMethod ?? undefined;
  return {
    nlp: render(input.nlp ?? '', params, unresolved),
    yamlScript: render(input.yamlScript ?? '', params, unresolved),
    script: render(input.script ?? '', params, unresolved),
    targetUrl: input.targetUrl ? render(input.targetUrl, params, unresolved) : undefined,
    stepContexts: renderStepContexts(input.stepContexts, params, unresolved),
    loginMethod: lm
      ? {
        ...lm,
        loginUrl: render(lm.loginUrl ?? '', params, unresolved),
        username: render(lm.username ?? '', params, unresolved),
        password: render(lm.password ?? '', params, unresolved),
        stepsNlp: lm.stepsNlp ? render(lm.stepsNlp, params, unresolved) : undefined,
        yamlScript: lm.yamlScript ? render(lm.yamlScript, params, unresolved) : undefined,
      }
      : undefined,
    unresolved,
  };
}

/** Midscene 用例缓存 id：无 cacheKey → caseId（现状）；有 → caseId__{cacheKey} */
export function cacheIdFor(caseId: string, cacheKey?: string | null): string {
  return cacheKey ? `${caseId}__${cacheKey}` : caseId;
}

/** Midscene 登录缓存 id：无 cacheKey → login_{id}（现状）；有 → login_{id}__{cacheKey} */
export function loginCacheIdFor(loginMethodId: string, cacheKey?: string | null): string {
  return cacheKey ? `login_${loginMethodId}__${cacheKey}` : `login_${loginMethodId}`;
}
