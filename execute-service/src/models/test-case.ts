// ── 用例输入（API 请求体） ──

export interface TestCaseInput {
  id: string;
  name: string;
  yamlScript?: string;
  nlp: string;
  timeout?: number;
  headless?: boolean;
  cacheContent?: string;
  executionMode?: 'NLP' | 'YAML' | 'CODE';
  /** CODE 模式：执行机直接运行的录制脚本（async function run(stp) 形态） */
  script?: string;
  /** CODE 模式步骤截图模式：ERROR=仅失败/AI兜底步骤（默认），ALL=全步骤截图 */
  screenshotMode?: 'ERROR' | 'ALL';
  trafficTaggingEnabled?: boolean;
  kafkaConfig?: KafkaConfig;
  loginMethod?: LoginMethodPayload;
  /** 平台下发的执行模型（映射为 Midscene 模型环境变量）；未配置时不下发，沿用执行端自身的环境变量 */
  executionModel?: ExecutionModel | null;
  targetUrl?: string;
  /** NLP 模式步骤级补充上下文：key 为 nlp 非空行 0-based 序号，value 为该步 context 文本 */
  stepContexts?: Record<string, string> | null;
  /** 统一步骤列表（唯一真相源）：NLP 模式按 opType 分发；缺省时退回按行 aiAct（存量兼容） */
  steps?: StepInput[] | null;
  /** 平台解析好的参数值表（${name} → value）。引擎入口用它渲染 nlp / yamlScript / script / targetUrl / 登录方式五字段 */
  params?: Record<string, string>;
  /** 缓存分片标识（含占位符的用例按环境分片：env_{环境ID} / base）。缺省 → 沿用 caseId 单一缓存 */
  cacheKey?: string;
  /** Midscene 深度定位（定位更准、更慢）；缺省关闭 */
  deepLocate?: boolean | null;
  /** Midscene 每步重规划次数上限；缺省按 Midscene 默认 */
  replanningCycleLimit?: number | null;
  /** 平台预创建的报告 ID（started / 终态回调原样带回） */
  reportId?: string | null;
  /** 计划内执行顺序：SERIAL 串行（默认）/ PARALLEL 并行 */
  executionConcurrency?: 'SERIAL' | 'PARALLEL' | null;
  /** 串行分组键：同组用例前一执行完才执行下一个 */
  serialGroupKey?: string | null;
}

/** Midscene 调优项（agent 初始化配置） */
export interface AgentTuning {
  deepLocate?: boolean;
  replanningCycleLimit?: number;
}

/**
 * 合并 Midscene 调优项：请求里显式传的值优先于 YAML agent: 段；两处都没有的项不出现在结果里（交给 Midscene 默认值）。
 */
export function mergeAgentTuning(
  request: { deepLocate?: boolean | null; replanningCycleLimit?: number | null } | undefined,
  yamlAgent: { deepLocate?: boolean | null; replanningCycleLimit?: number | null } | undefined,
): AgentTuning {
  const out: AgentTuning = {};
  const deepLocate = request?.deepLocate ?? yamlAgent?.deepLocate ?? null;
  if (deepLocate !== null) out.deepLocate = deepLocate;
  const limit = request?.replanningCycleLimit ?? yamlAgent?.replanningCycleLimit ?? null;
  if (limit !== null && limit !== undefined) out.replanningCycleLimit = limit;
  return out;
}

/**
 * 会在 Midscene 内部做元素定位的 YAML flow 动作键。
 * @midscene/core 1.12.2 只在动作调用级读取 deepLocate（Agent 构造参数里的 deepLocate 不生效），
 * 因此必须把 deepLocate 注入到每个 flow 动作项上。
 */
const LOCATE_FLOW_ACTION_KEYS = [
  'aiAct', 'aiAction', 'ai', 'aiTap', 'aiInput', 'aiKeyboardPress', 'aiScroll',
  'aiHover', 'aiDoubleClick', 'aiRightClick', 'aiLongPress', 'aiClearInput',
  'aiPinch', 'aiDragAndDrop', 'aiLocate',
] as const;

/** 走 Midscene 通用 action space 分支的动作键：对象写法时整个对象作为定位来源，需同步注入到对象内 */
const GENERIC_LOCATE_ACTION_KEYS = new Set<string>([
  'aiHover', 'aiDoubleClick', 'aiRightClick', 'aiLongPress', 'aiClearInput', 'aiPinch', 'aiDragAndDrop',
]);

function isPlainObject(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}

/**
 * 给单个 YAML flow 的定位类动作注入 deepLocate（不修改入参）。
 * 显式传入的调优值优先于 flow 项里已有的 deepLocate（与「请求值优先于 YAML」一致）；
 * deepLocate 不是布尔值时原样返回。
 */
export function applyFlowDeepLocate(flow: unknown, deepLocate: boolean | null | undefined): unknown {
  if (typeof deepLocate !== 'boolean' || !Array.isArray(flow)) return flow;
  return flow.map((item) => {
    if (!isPlainObject(item)) return item;
    const key = LOCATE_FLOW_ACTION_KEYS.find((k) => k in item);
    if (!key) return item;
    const out: Record<string, unknown> = { ...item, deepLocate };
    if (GENERIC_LOCATE_ACTION_KEYS.has(key) && isPlainObject(item[key])) {
      out[key] = { ...(item[key] as Record<string, unknown>), deepLocate };
    }
    return out;
  });
}

/** 给 YAML 任务列表的所有定位类 flow 动作注入 deepLocate（不修改入参） */
export function applyTasksDeepLocate<T extends { flow?: unknown }>(
  tasks: T[],
  deepLocate: boolean | null | undefined,
): T[] {
  if (typeof deepLocate !== 'boolean' || !Array.isArray(tasks)) return tasks;
  return tasks.map((task) => (
    task && Array.isArray(task.flow) ? { ...task, flow: applyFlowDeepLocate(task.flow, deepLocate) } : task
  ));
}

// 统一步骤载荷（平台下发，NLP 模式按 opType 分发）。与后端 StepPayload / 前端 steps 模型一致。
export interface StepInput {
  id?: string;
  /** 类型短名（act/tap/input/assert/query/...）；select/datePicker/check 编译为 aiAct */
  type?: string;
  name?: string;
  /** Midscene opType（aiAct/aiTap/aiInput/aiAssert/aiQuery/...）；缺省按 type 推导，默认 aiAct */
  opType?: string;
  /** 该步派生 NLP 意图行 */
  intent?: string;
  params?: Record<string, unknown>;
  /** 是否读写缓存（提取类与 datePicker 默认 false） */
  cacheable?: boolean;
  /** 提取步输出变量（Phase 3 写 runtime 作用域） */
  output?: string;
}

// 登录方式负载（type != none 时执行登录阶段，独立缓存 ID：login_{id}）
export interface LoginMethodPayload {
  id: string;
  type: 'none' | 'cas' | 'local';
  loginUrl?: string;
  username?: string;
  password?: string;
  stepsNlp?: string;
  yamlScript?: string;
  /** 平台保存的登录缓存（Midscene 缓存 YAML）；平台没有时不带。登录阶段前写入 login_{id}.cache.yaml */
  cacheContent?: string | null;
}

/** 执行模型：基础四项为执行规划模型，可选视觉识别模型（vision*，映射 Midscene insight 槽位） */
export interface ExecutionModel {
  baseUrl?: string | null;
  apiKey?: string | null;
  modelName: string;
  modelFamily?: string | null;
  /** 视觉识别模型：未配置时不下发，Midscene 沿用执行规划模型（默认槽位用于 Locate 定位，insight 槽位用于视觉识别） */
  visionBaseUrl?: string | null;
  visionApiKey?: string | null;
  visionModelName?: string | null;
  visionModelFamily?: string | null;
}

export interface KafkaConfig {
  enabled?: boolean;
  brokers?: string;
  topic?: string;
  clientId?: string;
  username?: string;
  password?: string;
}

// ── 原始 YAML 解析后的结构（Midscene 标准格式） ──

/** agent 配置段（对应 YAML 中的 agent: 节点） */
export interface YamlAgentConfig {
  testId?: string;
  groupName?: string;
  groupDescription?: string;
  generateReport?: boolean;
  autoPrintReportMsg?: boolean;
  reportFileName?: string;
  replanningCycleLimit?: number;
  deepLocate?: boolean;
  aiActContext?: string;
  cache?: {
    strategy: string;
    id: string;
  };
}

/** web 配置段（对应 YAML 中的 web: 节点） */
export interface YamlWebConfig {
  url: string;
  serve?: string;
  userAgent?: string;
  viewportWidth?: number;
  viewportHeight?: number;
  deviceScaleFactor?: number;
  cookie?: string;
  waitForNetworkIdle?: {
    timeout: number;
    continueOnNetworkIdleError: boolean;
  };
  output?: string;
  forceSameTabNavigation?: boolean;
}

/** 完整的 YAML 文档结构 */
export interface YamlDoc {
  agent?: YamlAgentConfig;
  web?: YamlWebConfig;
  tasks: Array<{
    name?: string;
    continueOnError?: boolean;
    flow: Array<Record<string, unknown>>;
  }>;
}
