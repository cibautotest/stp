import { z } from 'zod';

export const loginMethodSchema = z.object({
  id: z.string().min(1, 'loginMethod.id 不能为空'),
  type: z.enum(['none', 'cas', 'local']),
  loginUrl: z.string().nullish(),
  username: z.string().nullish(),
  password: z.string().nullish(),
  stepsNlp: z.string().nullish(),
  yamlScript: z.string().nullish(),
  cacheContent: z.string().nullish(),
});

/** 递归将对象中的 null 转为 undefined（Jackson 默认序列化 null 字段，与 TestCaseInput 的 optional 类型对齐） */
export function nullsToUndefined(value: unknown): any {
  if (Array.isArray(value)) return value.map(nullsToUndefined);
  if (value !== null && typeof value === 'object') {
    return Object.fromEntries(
      Object.entries(value as Record<string, unknown>).map(([k, v]) => [k, v === null ? undefined : nullsToUndefined(v)])
    );
  }
  return value === null ? undefined : value;
}

/** 统一步骤载荷（NLP 模式按 opType 分发；与后端 StepPayload / 前端 steps 模型一致） */
export const stepSchema = z.object({
  id: z.string().nullish(),
  type: z.string().nullish(),
  name: z.string().nullish(),
  opType: z.string().nullish(),
  intent: z.string().nullish(),
  params: z.record(z.unknown()).nullish(),
  cacheable: z.boolean().nullish(),
  output: z.string().nullish(),
});

export const executeSyncSchema = z.object({
  id: z.string().min(1, 'id 不能为空'),
  name: z.string().min(1, 'name 不能为空'),
  yamlScript: z.string().nullish(),
  timeout: z.number().int().min(1000, 'timeout 最小 1000ms（1秒）').nullish(),
  headless: z.boolean().nullish(),
  cacheContent: z.string().nullish(),
  nlp: z.string().min(1, 'nlp instruction must not be empty'),
  executionMode: z.enum(['NLP', 'YAML', 'CODE']).optional(),
  script: z.string().nullish(),
  screenshotMode: z.enum(['ERROR', 'ALL']).nullish(),
  trafficTaggingEnabled: z.boolean().nullish(),
  kafkaConfig: z.object({
    enabled: z.boolean().optional(),
    brokers: z.string().optional(),
    topic: z.string().optional(),
    clientId: z.string().optional(),
    username: z.string().optional(),
    password: z.string().optional(),
  }).nullish(),
  loginMethod: loginMethodSchema.nullish(),
  executionModel: z.object({
    baseUrl: z.string().nullish(),
    apiKey: z.string().nullish(),
    modelName: z.string().min(1),
    modelFamily: z.string().nullish(),
    visionBaseUrl: z.string().nullish(),
    visionApiKey: z.string().nullish(),
    visionModelName: z.string().nullish(),
    visionModelFamily: z.string().nullish(),
  }).nullish(),
  targetUrl: z.string().nullish(),
  stepContexts: z.record(z.string()).nullish(),
  steps: z.array(stepSchema).nullish(),
  params: z.record(z.string()).nullish(),
  cacheKey: z.string().nullish(),
  deepLocate: z.boolean().nullish(),
  replanningCycleLimit: z.number().int().min(1).max(50).nullish(),
  reportId: z.string().max(64).nullish(),
  executionConcurrency: z.enum(['SERIAL', 'PARALLEL']).nullish(),
  serialGroupKey: z.string().max(128).nullish(),
});

export const executeAsyncSchema = executeSyncSchema.omit({ yamlScript: true }).extend({
  nlp: z.string().min(1, 'nlp instruction must not be empty'),
  yamlScript: z.string().nullish(),
});

export const cancelSchema = z.object({
  executionId: z.string().min(1),
});

export const statusParamsSchema = z.object({
  executionId: z.string().min(1),
});

export type ExecuteSyncInput = z.infer<typeof executeSyncSchema>;
export type ExecuteAsyncInput = z.infer<typeof executeAsyncSchema>;
