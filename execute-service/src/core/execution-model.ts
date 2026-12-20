import type { ExecutionModel } from '../models/test-case.js';
import { logger } from '../utils/logger.js';

/** Midscene 读取模型配置的环境变量名 */
const ENV_KEYS = {
  baseUrl: 'MIDSCENE_MODEL_BASE_URL',
  apiKey: 'MIDSCENE_MODEL_API_KEY',
  modelName: 'MIDSCENE_MODEL_NAME',
  modelFamily: 'MIDSCENE_MODEL_FAMILY',
} as const;

type ModelField = keyof typeof ENV_KEYS;

/**
 * 执行端自身的模型配置（启动时读取一次，晚于 .env 加载、早于任何一次下发）。
 * 平台未下发执行模型时恢复为这份配置，保证"未下发"始终等于"使用执行端自身的配置"，
 * 而不是沿用上一次执行写入的值。
 */
let ownConfig: Record<string, string | undefined> | null = null;

function rememberOwnConfig(): void {
  if (ownConfig !== null) return;
  ownConfig = {};
  for (const key of Object.values(ENV_KEYS)) ownConfig[key] = process.env[key];
}

function restore(envKey: string, value: string | undefined): void {
  if (value === undefined) delete process.env[envKey];
  else process.env[envKey] = value;
}

/**
 * 把平台下发的执行模型写入进程环境变量（Midscene 在创建 Agent 时读取这些变量）。
 * - 下发了执行模型：只写入有值的项，其余项恢复为执行端自身的配置；
 * - 未下发：四个变量全部恢复为执行端自身的配置。
 * 返回本次写入的变量名。
 */
export function applyExecutionModel(model?: ExecutionModel | null): string[] {
  rememberOwnConfig();
  const written: string[] = [];
  for (const field of Object.keys(ENV_KEYS) as ModelField[]) {
    const envKey = ENV_KEYS[field];
    const value = model?.[field];
    if (typeof value === 'string' && value.trim() !== '') {
      process.env[envKey] = value;
      written.push(envKey);
    } else {
      restore(envKey, ownConfig![envKey]);
    }
  }
  if (written.length > 0) {
    logger.info({ env: written, modelName: model!.modelName }, '已应用平台下发的执行模型');
  }
  return written;
}
