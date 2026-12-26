import { randomUUID } from 'node:crypto';
import type { TestCaseInput } from '../models/test-case.js';
import type { ExecutionRecord, ExecutionResult } from '../models/execution.js';
import type { ProgressEvent } from '../models/progress.js';
import type { IQueue } from '../queue/interface.js';
import type { ProgressBus } from '../progress/bus.js';
import type { CancelManager } from './cancel-manager.js';
import type { ExecutionStore } from '../store/execution-store.js';
import type { ReportManager } from '../reports/manager.js';
import { WorkerPool } from './worker-pool.js';
import { getConfig } from '../config.js';
import { logger } from '../utils/logger.js';
import { NotFoundError, ValidationError } from '../utils/errors.js';
import { createExecutionRecord, toQueueTask } from './execution-record.js';
import { browserRegistry } from './browser-registry.js';

export class Orchestrator {
  private workerPool: WorkerPool;

  constructor(
    private queue: IQueue,
    private progressBus: ProgressBus,
    private cancelManager: CancelManager,
    private store: ExecutionStore,
    private reportManager: ReportManager,
  ) {
    this.workerPool = new WorkerPool(queue, progressBus, cancelManager, store, reportManager);
    this.workerPool.start();
  }

  // ── 同步执行 ──

  async executeSync(input: TestCaseInput): Promise<ExecutionResult> {
    const executionId = randomUUID();
    const config = getConfig();

    logger.info({ executionId, name: input.name }, '同步执行请求');

    // 1. 校验 YAML（基础校验）

    // 2. 创建执行记录（报告写盘文件名随任务一起确定，批量合并时据此定位文件）
    const queued = toQueueTask(executionId, input, config);
    const record = createExecutionRecord(executionId, input);
    record.reportFileName = queued.reportFileName;
    this.store.save(record);

    // 3. 启动进度监听，等待最终结果
    const resultPromise = this.waitForResult(executionId);

    // 4. 入队执行（同步等待结果）
    queued.timeout = input.timeout ?? config.SYNC_TIMEOUT_MS;
    await this.queue.enqueue(queued);

    const position = await this.queue.getPosition(executionId);
    this.progressBus.emit(executionId, { type: 'queued', position });

    // 5. 阻塞等待执行结果
    try {
      return await resultPromise;
    } catch (err) {
      throw err;
    }
  }

  // ── 异步执行 ──

  async executeAsync(input: TestCaseInput): Promise<{ executionId: string; status: string }> {
    const executionId = randomUUID();
    const config = getConfig();

    logger.info({ executionId, name: input.name }, '异步执行请求');

    // 1. 校验 YAML（基础校验）

    // 2. 创建执行记录（报告写盘文件名随任务一起确定，批量合并时据此定位文件）
    const queued = toQueueTask(executionId, input, config);
    const record = createExecutionRecord(executionId, input);
    record.status = 'queued';
    record.reportFileName = queued.reportFileName;
    this.store.save(record);

    // 3. 入队
    await this.queue.enqueue(queued);

    // 4. 推送 queued（只补排队位次，避免用旧记录覆盖 Worker 已写入的状态）
    const position = await this.queue.getPosition(executionId);
    this.store.update(executionId, { queuePosition: position });

    this.progressBus.emit(executionId, {
      type: 'queued',
      position,
    });

    return { executionId, status: 'queued' };
  }

  // ── 状态查询 ──

  async getStatus(executionId: string): Promise<Partial<ExecutionRecord>> {
    const record = this.store.get(executionId);
    if (!record) {
      // 执行记录是内存态，服务重启后必然丢失；用 404 语义让调用方（平台）能区分
      //「任务已不存在，无需继续轮询」和「引擎内部错误，可稍后重试」。
      throw new NotFoundError(`执行记录不存在: ${executionId}`);
    }

    const position = await this.queue.getPosition(executionId);
    if (position >= 0) {
      record.queuePosition = position;
    }

    return {
      executionId: record.executionId,
      status: record.status,
      progress: record.progress,
      startedAt: record.startedAt,
      completedAt: record.completedAt,
      duration: record.duration,
      reportUrl: record.reportUrl,
      error: record.error,
      queuePosition: record.queuePosition,
    };
  }

  // ── 取消执行 ──

  async cancel(executionId: string): Promise<{ success: boolean; message: string }> {
    const record = this.store.get(executionId);
    if (!record) {
      return { success: false, message: '执行记录不存在' };
    }

    if (record.status === 'completed' || record.status === 'failed' || record.status === 'cancelled') {
      // 已结束/已取消的任务重复取消视为幂等成功，避免平台收到 4xx 误报
      return { success: true, message: '执行已结束' };
    }

    const dequeued = await this.queue.remove(executionId);
    if (dequeued) {
      record.status = 'cancelled';
      this.store.save(record);
      this.progressBus.emit(executionId, {
        type: 'cancelled',
        message: '用户取消执行',
      });
      return { success: true, message: '已取消队列中的任务' };
    }

    // 运行中或已出队等待并发位/串行分组：标记取消信号，并强制关闭该执行名下的浏览器实例
    this.cancelManager.cancel(executionId);
    await browserRegistry.closeExecution(executionId);
    if (record.status === 'queued' || record.status === 'pending') {
      record.status = 'cancelled';
      record.completedAt = new Date().toISOString();
      this.store.save(record);
    }
    return { success: true, message: '已发送取消信号，执行将尽快停止' };
  }

  // ── 内部：等待同步执行结果 ──

  private waitForResult(executionId: string): Promise<ExecutionResult> {
    return new Promise((resolve, reject) => {
      const handler = (event: ProgressEvent) => {
        if (event.type === 'completed') {
          const record = this.store.get(executionId);
          if (record?.result) {
            resolve(record.result);
          } else {
            resolve(event.result);
          }
        } else if (event.type === 'failed') {
          // 失败时也从 store 获取完整结果（包含 reportUrl），而非直接 reject
          const record = this.store.get(executionId);
          if (record?.result) {
            resolve(record.result);
          } else {
            // 兜底：构建一个带 reportUrl 的失败结果
            const reportUrl = null;
            resolve({
              executionId,
              status: 'failed',
              tasks: [],
              reportUrl,
            });
          }
        } else if (event.type === 'cancelled') {
          reject(new Error(event.message || '执行已取消'));
        }
      };
      this.progressBus.subscribe(executionId, handler);
    });
  }
}
