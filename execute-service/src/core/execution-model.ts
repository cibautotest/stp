import type { ExecutionModel } from '../models/test-case.js';
import { logger } from '../utils/logger.js';

/** 一组模型配置对应的四个 Midscene 环境变量 */
interface ModelEnvKeys {
  baseUrl: string;
  apiKey: string;
  modelName: string;
  modelFamily: string;
}

/** 默认模型槽位：承载执行规划模型（Midscene 初始化必需的基础模型） */
const DEFAULT_ENV: ModelEnvKeys = {
  baseUrl: 'MIDSCENE_MODEL_BASE_URL',
  apiKey: 'MIDSCENE_MODEL_API_KEY',
  modelName: 'MIDSCENE_MODEL_NAME',
  modelFamily: 'MIDSCENE_MODEL_FAMILY',
};

/** 规划模型槽位：任务规划/动作规划使用 */
const PLANNING_ENV: ModelEnvKeys = {
  baseUrl: 'MIDSCENE_PLANNING_MODEL_BASE_URL',
  apiKey: 'MIDSCENE_PLANNING_MODEL_API_KEY',
  modelName: 'MIDSCENE_PLANNING_MODEL_NAME',
  modelFamily: 'MIDSCENE_PLANNING_MODEL_FAMILY',
};

/** 视觉识别模型槽位（Midscene insight）：元素定位/视觉理解使用 */
const VISION_ENV: ModelEnvKeys = {
  baseUrl: 'MIDSCENE_INSIGHT_MODEL_BASE_URL',
  apiKey: 'MIDSCENE_INSIGHT_MODEL_API_KEY',
  modelName: 'MIDSCENE_INSIGHT_MODEL_NAME',
  modelFamily: 'MIDSCENE_INSIGHT_MODEL_FAMILY',
};

const MODEL_FIELDS = ['baseUrl', 'apiKey', 'modelName', 'modelFamily'] as const;

const ALL_ENV_KEYS = [
  ...Object.values(DEFAULT_ENV),
  ...Object.values(PLANNING_ENV),
  ...Object.values(VISION_ENV),
];

interface ModelGroup {
  baseUrl?: string | null;
  apiKey?: string | null;
  modelName?: string | null;
  modelFamily?: string | null;
}

/**
 * 执行端自身的模型配置（启动时读取一次，晚于 .env 加载、早于任何一次下发）。
 * 平台未下发某一组模型时恢复为这份配置，保证"未下发"始终等于"使用执行端自身的配置"，
 * 而不是沿用上一次执行写入的值。
 */
let ownConfig: Record<string, string | undefined> | null = null;

function rememberOwnConfig(): void {
  if (ownConfig !== null) return;
  ownConfig = {};
  for (const key of ALL_ENV_KEYS) ownConfig[key] = process.env[key];
}

function restore(envKey: string, value: string | undefined): void {
  if (value === undefined) delete process.env[envKey];
  else process.env[envKey] = value;
}

function isNonBlank(value: unknown): value is string {
  return typeof value === 'string' && value.trim() !== '';
}

function restoreGroup(keys: ModelEnvKeys): void {
  for (const field of MODEL_FIELDS) restore(keys[field], ownConfig![keys[field]]);
}

function writeGroup(keys: ModelEnvKeys, group: ModelGroup | null | undefined, written: string[]): void {
  for (const field of MODEL_FIELDS) {
    const envKey = keys[field];
    const value = group?.[field];
    if (isNonBlank(value)) {
      process.env[envKey] = value;
      written.push(envKey);
    } else {
      restore(envKey, ownConfig![envKey]);
    }
  }
}

/**
 * 把平台下发的模型写入进程环境变量（Midscene 在创建 Agent 时读取这些变量）：
 * - 视觉识别模型（vision*）在 Base URL 与模型名齐全时写入默认槽位 `MIDSCENE_MODEL_*` 与
 *   `MIDSCENE_INSIGHT_MODEL_*`：Midscene 的 Locate 视觉定位使用默认槽位，aiQuery/aiAssert/aiWaitFor 使用 insight 槽位；
 *   视觉模型未配置时默认槽位使用基础四项并恢复 insight 自身配置；
 * - 执行规划模型（基础四项）在 Base URL 与模型名齐全时写入规划槽位 `MIDSCENE_PLANNING_MODEL_*`，
 *   未配置/不完整时恢复执行端自身配置（Midscene 规划回退到默认槽位 = 视觉模型/基础模型）；
 * - 缺字段或未下发的分组恢复为执行端自身的配置。
 * 返回本次写入的变量名。
 */
export function applyExecutionModel(model?: ExecutionModel | null): string[] {
  rememberOwnConfig();
  const written: string[] = [];

  const vision: ModelGroup | undefined = model
    ? {
      baseUrl: model.visionBaseUrl,
      apiKey: model.visionApiKey,
      modelName: model.visionModelName,
      modelFamily: model.visionModelFamily,
    }
    : undefined;
  const hasVision = !!vision && isNonBlank(vision.baseUrl) && isNonBlank(vision.modelName);
  const hasPlanning = isNonBlank(model?.baseUrl) && isNonBlank(model?.modelName);

  // 默认槽位：Midscene 的 Locate 视觉定位使用该槽位；视觉模型优先，未配置视觉模型时使用基础四项
  writeGroup(DEFAULT_ENV, hasVision ? vision : model, written);
  // 规划槽位：执行规划模型；未配置时恢复自身配置，Midscene 回退默认槽位（视觉模型）
  if (hasPlanning) {
    writeGroup(PLANNING_ENV, model, written);
  } else {
    restoreGroup(PLANNING_ENV);
  }
  // 视觉识别槽位：视觉模型；未配置时恢复自身配置，Midscene 回退默认槽位
  if (hasVision) {
    writeGroup(VISION_ENV, vision, written);
  } else {
    restoreGroup(VISION_ENV);
  }

  if (written.length > 0) {
    logger.info({ env: written, modelName: model!.modelName }, '已应用平台下发的执行模型');
  }
  return written;
}
