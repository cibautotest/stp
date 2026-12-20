import { z } from 'zod';
import { executeAsyncSchema, nullsToUndefined } from '../api/schemas.js';
import type { TestCaseInput } from '../models/test-case.js';

/** 作业 ID / 平台预生成的执行 ID 的字符规则（同时用于目录名与容器名，不允许路径字符） */
export const ID_PATTERN = /^[A-Za-z0-9_-]{1,128}$/;

const idSchema = z.string().regex(ID_PATTERN, '只能包含字母、数字、下划线、中划线，长度 1-128');

/** 作业文件中的单条用例：与 /execute/async 请求体同构，外加平台预生成的 executionId */
export const jobItemSchema = executeAsyncSchema.extend({
  executionId: idSchema,
});

export const jobFileSchema = z.object({
  jobId: idSchema,
  items: z.array(jobItemSchema).min(1, 'items 至少包含一条用例'),
  executionConcurrency: z.enum(['SERIAL', 'PARALLEL']).optional(),
  merge: z
    .object({
      reportId: idSchema,
      batchName: z.string().min(1).optional(),
    })
    .nullish(),
});

export type JobItem = TestCaseInput & { executionId: string };
export type JobFile = {
  jobId: string;
  items: JobItem[];
  executionConcurrency?: 'SERIAL' | 'PARALLEL';
  merge?: { reportId: string; batchName?: string };
};

export type ParseJobFileResult =
  | { ok: true; data: JobFile }
  | { ok: false; error: string };

/**
 * 校验作业文件。平台（Jackson）序列化时会输出 null 字段，先统一转为 undefined 再校验，
 * 与 HTTP 入口对请求体的处理一致；因此校验结果中的可选字段不含 null。
 */
export function parseJobFile(raw: unknown): ParseJobFileResult {
  const result = jobFileSchema.safeParse(nullsToUndefined(raw));
  if (result.success) return { ok: true, data: result.data as unknown as JobFile };

  const details = result.error.issues
    .map(issue => `${issue.path.join('.') || '(root)'}: ${issue.message}`)
    .join('; ');
  return { ok: false, error: details };
}
