import { chromium, type Browser, type LaunchOptions } from 'playwright';
import { createLogger } from '../utils/logger.js';

const log = createLogger('BrowserRegistry');

type Launcher = (options: LaunchOptions) => Promise<Browser>;

/**
 * 浏览器实例登记表
 *
 * 解决的问题：Runner 中 `launch → newContext → 登录阶段 → 导航` 这一段位于 try/finally 之外，
 * 任一步失败（登录失败、URL 非法、超 context 数量等）时浏览器进程不会被关闭，常驻内存（每个 300-500MB）。
 *
 * 用法：
 *   - Runner 统一通过 `launch(executionId, opts)` 启动并登记；
 *   - 正常/异常收尾走 `closeExecution(executionId)`（幂等，可重复调用）；
 *   - 执行超时时由 Worker 调用 `closeExecution` 强制关闭，释放实际并发；
 *   - 进程退出时调用 `closeAll()` 兜底，避免残留 Chrome。
 */
export class BrowserRegistry {
  private readonly byExecution = new Map<string, Set<Browser>>();

  constructor(private readonly launcher: Launcher = (opts) => chromium.launch(opts)) {}

  async launch(executionId: string, options: LaunchOptions): Promise<Browser> {
    const browser = await this.launcher(options);
    let set = this.byExecution.get(executionId);
    if (!set) {
      set = new Set<Browser>();
      this.byExecution.set(executionId, set);
    }
    set.add(browser);
    // 浏览器自行断开（崩溃 / 外部关闭 / 正常 close）时自动注销，避免登记表泄漏
    browser.once('disconnected', () => this.forget(executionId, browser));
    log.debug({ executionId, live: this.count(executionId) }, '浏览器已登记');
    return browser;
  }

  /** 关闭并注销某次执行名下的全部浏览器（幂等；单个关闭失败不影响其余） */
  async closeExecution(executionId: string): Promise<void> {
    const set = this.byExecution.get(executionId);
    if (!set) return;
    this.byExecution.delete(executionId);
    await Promise.all(
      [...set].map((b) =>
        b.close().catch((err) => {
          log.warn({ executionId, err }, '关闭浏览器失败（忽略）');
        }),
      ),
    );
  }

  /** 进程退出兜底：关闭所有在册浏览器 */
  async closeAll(): Promise<void> {
    const ids = [...this.byExecution.keys()];
    await Promise.all(ids.map((id) => this.closeExecution(id)));
  }

  count(executionId: string): number {
    return this.byExecution.get(executionId)?.size ?? 0;
  }

  get total(): number {
    let n = 0;
    for (const set of this.byExecution.values()) n += set.size;
    return n;
  }

  private forget(executionId: string, browser: Browser): void {
    const set = this.byExecution.get(executionId);
    if (!set) return;
    set.delete(browser);
    if (set.size === 0) this.byExecution.delete(executionId);
  }
}

export const browserRegistry = new BrowserRegistry();
