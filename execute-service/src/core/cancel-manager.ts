import { createLogger } from '../utils/logger.js';

const log = createLogger('CancelManager');

export class CancelManager {
  private controllers = new Map<string, AbortController>();
  /** 已请求取消的执行 ID：即使控制器尚未注册（任务排队/等待并发位），也能阻止其继续启动 */
  private cancelled = new Set<string>();

  register(executionId: string, controller: AbortController): void {
    this.controllers.set(executionId, controller);
    if (this.cancelled.has(executionId) && !controller.signal.aborted) {
      controller.abort();
    }
    log.debug({ executionId }, '取消控制器已注册');
  }

  cancel(executionId: string): boolean {
    this.cancelled.add(executionId);
    const ctrl = this.controllers.get(executionId);
    if (ctrl && !ctrl.signal.aborted) {
      ctrl.abort();
    }
    // 保留控制器直到 Worker finally 调 remove：运行器/Worker catch 仍需 isCancelled 判定取消态
    log.info({ executionId }, '执行任务已取消');
    return true;
  }

  remove(executionId: string): void {
    this.controllers.delete(executionId);
    this.cancelled.delete(executionId);
    log.debug({ executionId }, '取消控制器已移除');
  }

  isCancelled(executionId: string): boolean {
    if (this.cancelled.has(executionId)) return true;
    const ctrl = this.controllers.get(executionId);
    return ctrl ? ctrl.signal.aborted : false;
  }

  /** 取取消信号（Runner 监听 abort 关闭浏览器以打断在飞步骤） */
  signalOf(executionId: string): AbortSignal | undefined {
    return this.controllers.get(executionId)?.signal;
  }
}
