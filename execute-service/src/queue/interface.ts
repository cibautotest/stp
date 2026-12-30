// ── 队列任务 ──

import type { ExecutionModel, KafkaConfig, LoginMethodPayload, StepInput } from '../models/test-case.js';

export interface QueueTask {
  executionId: string;
  caseId: string;        // 用例 ID（来自 API 请求的 id 字段）
  name: string;
  yamlScript: string;
  nlp: string;
  timeout: number;
  headless: boolean;
  cacheContent?: string;
  reportFileName: string;
  executionMode?: 'NLP' | 'YAML' | 'CODE';
  /** CODE 模式：录制脚本内容 */
  script?: string;
  /** CODE 模式步骤截图模式：ERROR=仅失败/AI兜底步骤（默认），ALL=全步骤截图 */
  screenshotMode?: 'ERROR' | 'ALL';
  trafficTaggingEnabled?: boolean;
  kafkaConfig?: KafkaConfig;
  loginMethod?: LoginMethodPayload;
  /** 平台下发的执行模型；未配置时为空 */
  executionModel?: ExecutionModel | null;
  targetUrl?: string;
  /** NLP 模式步骤级补充上下文：key 为 nlp 非空行 0-based 序号，value 为该步 context 文本 */
  stepContexts?: Record<string, string>;
  /** 统一步骤列表（唯一真相源）：NLP 模式按 opType 分发；缺省退回按行 aiAct */
  steps?: StepInput[];
  /** Midscene 深度定位 / 重规划次数（请求透传，缺省按默认） */
  deepLocate?: boolean | null;
  replanningCycleLimit?: number | null;
  /** 平台解析好的参数值表（原始文本在 worker 入口渲染；原始文本保留给录制器做占位符还原） */
  params?: Record<string, string>;
  /** 缓存分片标识；缺省沿用 caseId */
  cacheKey?: string;
  /** 平台预创建的报告 ID */
  reportId?: string;
  /** 计划内执行顺序：SERIAL / PARALLEL */
  executionConcurrency?: 'SERIAL' | 'PARALLEL';
  /** 串行分组键：同组用例串行执行 */
  serialGroupKey?: string;
}

// ── 队列接口 ──

export interface IQueue {
  enqueue(task: QueueTask): Promise<void>;
  dequeue(): Promise<QueueTask | null>;
  remove(executionId: string): Promise<boolean>;
  getPosition(executionId: string): Promise<number>;
  getQueueLength(): Promise<number>;
  onTask(handler: (task: QueueTask) => Promise<void>): void;
}
