import fs from 'node:fs/promises';
import path from 'node:path';
import type { QueueTask } from '../queue/interface.js';
import type { AppConfig } from '../config.js';
import type { ExecutionStore } from '../store/execution-store.js';
import type { MergeRequest, MergeResult } from '../reports/merge.js';
import type { JobFile, JobItem } from './schema.js';
import { createExecutionRecord, reportFileName, toQueueTask as buildQueueTask } from '../core/execution-record.js';
import { logger } from '../utils/logger.js';

/** 作业退出码：全部用例到达终态且合并成功（或未配置合并） */
export const EXIT_OK = 0;
/** 作业退出码：未捕获异常或合并失败（用例失败不算作业失败，由每条用例的结果回调表达） */
export const EXIT_JOB_ERROR = 2;

export type JobRunnerConfig = Pick<AppConfig, 'EXECUTION_TIMEOUT_MS' | 'BROWSER_HEADLESS' | 'OBSERVABILITY_ENABLED'>;

export interface JobRunnerDeps {
  store: ExecutionStore;
  config: JobRunnerConfig;
  /** 单条用例的完整闭环（默认为 Worker.execute） */
  execute: (task: QueueTask) => Promise<void>;
  /** 报告合并（仅在作业配置了 merge 时调用） */
  mergeReports?: (request: MergeRequest) => Promise<MergeResult>;
  /** 工作目录，默认 process.cwd() */
  cwd?: string;
}

/** 作业条目 → 队列任务：executionId 取平台预生成值，其余缺省规则与 HTTP 异步执行一致 */
export function toQueueTask(item: JobItem, config: JobRunnerConfig): QueueTask {
  return buildQueueTask(item.executionId, item, config);
}

const DOWNLOADS_DIR = path.join('midscene_run', 'downloads');

/** 清空下载目录内容（保留目录本身）；目录不存在时创建 */
export async function clearDownloadsDir(cwd: string = process.cwd()): Promise<void> {
  const dir = path.join(cwd, DOWNLOADS_DIR);
  await fs.rm(dir, { recursive: true, force: true });
  await fs.mkdir(dir, { recursive: true });
}

/**
 * 执行作业中的用例并合并报告。
 * 默认按顺序串行（每条用例前清空下载目录，避免前一条的下载文件干扰后一条的文件断言）；
 * 作业显式配置 executionConcurrency='PARALLEL' 时并行执行所有用例。
 * 单条用例的意外不中断后续，但会使作业退出码为 EXIT_JOB_ERROR。
 */
export async function runJob(job: JobFile, deps: JobRunnerDeps): Promise<number> {
  const cwd = deps.cwd ?? process.cwd();
  const reportFileNames: Record<string, string> = {};
  let errorCount = 0;

  const runOne = async (item: JobItem, clearBefore: boolean): Promise<void> => {
    if (clearBefore) await clearDownloadsDir(cwd);
    const task = toQueueTask(item, deps.config);
    reportFileNames[item.executionId] = task.reportFileName;

    deps.store.save({ ...createExecutionRecord(task.executionId, item), status: 'queued' });

    logger.info({ jobId: job.jobId, executionId: task.executionId, name: task.name }, '作业用例开始');
    try {
      await deps.execute(task);
    } catch (err) {
      errorCount++;
      logger.error({ jobId: job.jobId, executionId: task.executionId, err }, '作业用例执行出现未捕获异常');
    }
  };

  if (job.executionConcurrency === 'PARALLEL') {
    await clearDownloadsDir(cwd);
    await Promise.all(job.items.map(item => runOne(item, false)));
  } else {
    for (const item of job.items) {
      await runOne(item, true);
    }
  }

  if (job.merge) {
    try {
      const result = await deps.mergeReports?.({
        executionIds: job.items.map(item => item.executionId),
        batchName: job.merge.batchName,
        reportFileNames,
        reportId: job.merge.reportId,
      });
      if (!result?.success) {
        errorCount++;
        logger.error({ jobId: job.jobId, reportId: job.merge.reportId, error: result?.error }, '作业合并报告失败');
      }
    } catch (err) {
      errorCount++;
      logger.error({ jobId: job.jobId, reportId: job.merge.reportId, err }, '作业合并报告出现未捕获异常');
    }
  }

  return errorCount === 0 ? EXIT_OK : EXIT_JOB_ERROR;
}

export { reportFileName };
