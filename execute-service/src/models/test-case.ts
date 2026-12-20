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
  /** 平台下发的执行模型（映射为 MIDSCENE_MODEL_* 环境变量）；未配置时不下发，沿用执行端自身的环境变量 */
  executionModel?: ExecutionModel | null;
  targetUrl?: string;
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

export interface ExecutionModel {
  baseUrl?: string | null;
  apiKey?: string | null;
  modelName: string;
  modelFamily?: string | null;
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
