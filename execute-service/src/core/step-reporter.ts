import { getConfig } from '../config.js';
import { logger } from '../utils/logger.js';
import type { StepPlanItem } from './step-plan.js';

export type StepFinishStatus = 'success' | 'error';

export interface StepSnapshotItem {
  index: number;
  status: StepFinishStatus;
  durationMs?: number;
  errorMessage?: string;
}

export interface StepFinishInput extends StepSnapshotItem {
  /** JPEG base64 截图 */
  screenshot?: string;
}

export interface StepReporterOptions {
  /** 平台内部报告接口基地址（默认 PLATFORM_REPORT_UPLOAD_URL） */
  baseUrl?: string;
  /** 上报令牌（默认 REPORT_UPLOAD_TOKEN） */
  token?: string;
  fetchImpl?: typeof fetch;
  /** 失败后重试次数（不含首次），默认 2 */
  retries?: number;
  /** 单次请求超时（毫秒），默认 10000 */
  timeoutMs?: number;
}

function sleep(ms: number): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

/**
 * 步骤执行记录上报器（HTTP + X-Report-Upload-Token）。
 * - 尽力而为：任何网络/服务端错误只告警，不影响用例执行；
 * - 单请求超时 + 重试（默认 2 次），4xx（除 408/429）不重试；
 * - 维护内存中的步骤最终状态，终态前可发送 snapshot 兜底对账。
 */
export class StepReporter {
  private readonly enabled: boolean;
  private readonly baseUrl: string;
  private readonly token: string;
  private readonly fetchImpl: typeof fetch;
  private readonly retries: number;
  private readonly timeoutMs: number;
  private readonly snapshots = new Map<number, StepSnapshotItem>();

  constructor(
    private readonly executionId: string,
    private readonly reportId?: string | number | null,
    options: StepReporterOptions = {},
  ) {
    this.enabled = reportId !== undefined && reportId !== null && String(reportId).trim() !== '';
    this.fetchImpl = options.fetchImpl ?? fetch;
    this.retries = options.retries ?? 2;
    this.timeoutMs = options.timeoutMs ?? 10000;
    if (!this.enabled) {
      // 无 reportId（调试执行 / 单测）时完全 no-op，不读取平台配置
      this.baseUrl = '';
      this.token = '';
      return;
    }
    const needConfig = !options.baseUrl || !options.token;
    const config = needConfig ? getConfig() : undefined;
    this.baseUrl = (options.baseUrl ?? config!.PLATFORM_REPORT_UPLOAD_URL).replace(/\/+$/, '');
    this.token = options.token ?? config!.REPORT_UPLOAD_TOKEN;
  }

  /** 是否启用上报（无 reportId 时静默 no-op，如调试执行） */
  get isEnabled(): boolean {
    return this.enabled;
  }

  /** 上报步骤计划（开始执行时一次性发送） */
  async reportPlan(steps: StepPlanItem[]): Promise<void> {
    if (!this.enabled || steps.length === 0) return;
    await this.post('plan', {
      executionId: this.executionId,
      steps: steps.map((s) => ({ index: s.index, label: s.label, phase: s.phase })),
    });
  }

  /** 上报单个步骤结束（状态 + 耗时 + 错误 + 截图） */
  async finishStep(input: StepFinishInput): Promise<void> {
    const snapshot: StepSnapshotItem = {
      index: input.index,
      status: input.status,
      durationMs: input.durationMs,
      errorMessage: input.errorMessage,
    };
    this.snapshots.set(input.index, snapshot);
    if (!this.enabled) return;
    await this.post(`${input.index}/finish`, {
      executionId: this.executionId,
      ...snapshot,
      screenshot: input.screenshot,
    });
  }

  /** 终态兜底：上报全部步骤的最终状态（不含截图） */
  async reportSnapshot(): Promise<void> {
    if (!this.enabled || this.snapshots.size === 0) return;
    const steps = [...this.snapshots.values()].sort((a, b) => a.index - b.index);
    await this.post('snapshot', { executionId: this.executionId, steps });
  }

  /** 当前内存中的步骤快照（测试/排障用） */
  getSnapshot(): StepSnapshotItem[] {
    return [...this.snapshots.values()].sort((a, b) => a.index - b.index);
  }

  private async post(pathSuffix: string, body: unknown): Promise<boolean> {
    const url = `${this.baseUrl}/${encodeURIComponent(String(this.reportId))}/steps/${pathSuffix}`;
    let lastError = '';
    for (let attempt = 0; attempt <= this.retries; attempt++) {
      const controller = new AbortController();
      const timer = setTimeout(() => controller.abort(), this.timeoutMs);
      try {
        const res = await this.fetchImpl(url, {
          method: 'POST',
          headers: {
            'content-type': 'application/json',
            'x-report-upload-token': this.token,
          },
          body: JSON.stringify(body),
          signal: controller.signal,
        });
        if (res.ok) return true;
        lastError = `HTTP ${res.status}`;
        // 4xx 客户端错误（408/429 除外）重试无意义
        if (res.status >= 400 && res.status < 500 && res.status !== 408 && res.status !== 429) {
          logger.warn({ executionId: this.executionId, reportId: this.reportId, url, status: res.status }, '步骤上报被平台拒绝（忽略）');
          return false;
        }
      } catch (err) {
        lastError = (err as Error)?.message || String(err);
      } finally {
        clearTimeout(timer);
      }
      if (attempt < this.retries) await sleep(300 * (attempt + 1));
    }
    logger.warn({ executionId: this.executionId, reportId: this.reportId, url, error: lastError }, '步骤上报失败（已重试，忽略）');
    return false;
  }
}
