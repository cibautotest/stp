import type { Page } from 'playwright';
import type { StepPlan } from './step-plan.js';
import type { StepFinishStatus, StepReporter } from './step-reporter.js';
import { errorMessageOf, truncateText } from './step-plan.js';

/** 传给 Runner 的步骤执行上下文（报告器 + 计划） */
export interface StepContext {
  tracker: StepTracker;
  plan: StepPlan;
}

/**
 * 步骤执行跟踪器：记录每步开始时间、在步结束时截图并上报。
 * 所有异常内部吞掉（只告警），保证上报失败不影响用例执行。
 */
export class StepTracker {
  private page: Page | undefined;
  private readonly starts = new Map<number, number>();

  constructor(private readonly reporter: StepReporter) {}

  /** Runner 创建 page 后注入截图目标 */
  setPage(page: Page): void {
    this.page = page;
  }

  /** 标记步骤开始（记录耗时起点；0 为 NLP 打开页面步骤，允许记录） */
  start(index: number): void {
    if (index == null || index < 0) return;
    this.starts.set(index, Date.now());
  }

  /** 步骤结束：计算耗时、截图并上报状态（0 为 NLP 打开页面步骤，允许记录） */
  async finish(index: number, status: StepFinishStatus, error?: unknown): Promise<void> {
    if (index == null || index < 0) return;
    const startedAt = this.starts.get(index);
    this.starts.delete(index);
    const durationMs = startedAt != null ? Math.max(Date.now() - startedAt, 0) : undefined;
    const screenshot = await this.capture();
    const errorMessage = error == null ? undefined : truncateText(errorMessageOf(error), 1000);
    try {
      await this.reporter.finishStep({ index, status, durationMs, errorMessage, screenshot });
    } catch {
      // 上报器自身已保证不抛；此处兜底
    }
  }

  /** 截取当前页面 JPEG（base64）；页面不可用时返回 undefined */
  async capture(): Promise<string | undefined> {
    const page = this.page;
    if (!page || page.isClosed()) return undefined;
    try {
      const buf = await page.screenshot({ type: 'jpeg', quality: 60 });
      return buf.toString('base64');
    } catch {
      return undefined;
    }
  }
}
