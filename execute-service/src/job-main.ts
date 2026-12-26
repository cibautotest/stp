import fs from 'node:fs';
import path from 'node:path';
import { getConfig } from './config.js';
import { logger } from './utils/logger.js';
import { redactSecrets } from './utils/redact.js';
import { progressBus } from './progress/bus.js';
import { CancelManager } from './core/cancel-manager.js';
import { Worker } from './core/worker.js';
import { ExecutionStore } from './store/execution-store.js';
import { ReportManager } from './reports/manager.js';
import { BatchReportMerger } from './reports/merge.js';
import { parseJobFile } from './job/schema.js';
import { runJob, EXIT_JOB_ERROR } from './job/runner.js';

/**
 * 作业模式入口（容器一次性运行）：
 *   读取 ${STP_JOB_DIR}/job.json → 逐条执行 → 可选合并报告 → 以退出码表示作业结果后退出。
 * 不创建队列、Worker 池、HTTP 服务和清理定时任务。
 */
const DEFAULT_JOB_DIR = '/stp/job';

function finish(code: number, message: string): never {
  logger.info({ code, message }, '作业结束');
  process.exit(code);
}

// 平台节点取消作业时 agent 会 docker stop 容器：收到终止信号后立即退出，容器内浏览器随容器一并结束
process.on('SIGTERM', () => finish(0, '收到停止信号，作业容器退出'));
process.on('SIGINT', () => finish(0, '收到中断信号，作业容器退出'));

async function main(): Promise<void> {
  // 配置缺失（如 REPORT_UPLOAD_TOKEN）时 getConfig 自行输出"环境变量配置错误"并退出
  const config = getConfig();
  logger.info({ config: redactSecrets(config) }, '执行引擎作业模式启动');

  const jobFile = path.join(process.env.STP_JOB_DIR?.trim() || DEFAULT_JOB_DIR, 'job.json');

  let raw: unknown;
  try {
    // 去掉可能存在的 UTF-8 BOM（部分工具写文件时会带上），否则 JSON.parse 失败
    raw = JSON.parse(fs.readFileSync(jobFile, 'utf8').replace(/^\uFEFF/, ''));
  } catch (err) {
    logger.error({ jobFile, err }, '作业文件不存在或不是合法 JSON');
    finish(EXIT_JOB_ERROR, '作业文件无效');
  }

  const parsed = parseJobFile(raw);
  if (!parsed.ok) {
    logger.error({ jobFile, error: parsed.error }, '作业文件校验失败');
    finish(EXIT_JOB_ERROR, '作业文件无效');
  }

  const store = new ExecutionStore();
  const reportManager = new ReportManager();
  const cancelManager = new CancelManager();
  const worker = new Worker(progressBus, cancelManager, store, reportManager);
  const merger = new BatchReportMerger(reportManager, store);

  const code = await runJob(parsed.data, {
    store,
    config,
    execute: task => worker.execute(task),
    mergeReports: request => merger.mergeReports(request),
  });

  finish(code, code === EXIT_JOB_ERROR ? '作业流程存在异常' : '作业流程完整');
}

main().catch((err) => {
  logger.error({ err }, '作业执行出现未捕获异常');
  process.exit(EXIT_JOB_ERROR);
});
