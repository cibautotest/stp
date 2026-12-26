/**
 * 取消链路单测（不启动真实浏览器）
 * 覆盖点：
 *   - CancelManager 在控制器尚未注册时也能记住取消请求，后注册的控制器立即 abort
 *   - Orchestrator.cancel：运行中任务标记取消并成功返回；已结束任务幂等成功；排队任务直接置取消
 */
import { describe, it, expect } from 'vitest';
import { CancelManager } from '../src/core/cancel-manager.js';
import { Orchestrator } from '../src/core/orchestrator.js';
import { ExecutionStore } from '../src/store/execution-store.js';

describe('CancelManager', () => {
  it('先取消后注册：注册时控制器立即 abort，isCancelled 为 true', () => {
    const manager = new CancelManager();
    expect(manager.isCancelled('e1')).toBe(false);

    expect(manager.cancel('e1')).toBe(true);
    expect(manager.isCancelled('e1')).toBe(true);

    const controller = new AbortController();
    manager.register('e1', controller);
    expect(controller.signal.aborted).toBe(true);
    expect(manager.signalOf('e1')?.aborted).toBe(true);

    manager.remove('e1');
    expect(manager.isCancelled('e1')).toBe(false);
  });

  it('运行中取消：abort 控制器且返回 true', () => {
    const manager = new CancelManager();
    const controller = new AbortController();
    manager.register('e2', controller);

    expect(manager.cancel('e2')).toBe(true);
    expect(controller.signal.aborted).toBe(true);
    expect(manager.isCancelled('e2')).toBe(true);
  });
});

describe('Orchestrator.cancel', () => {
  function build(removeResult: boolean) {
    const store = new ExecutionStore();
    const progress: any[] = [];
    const queue = {
      onTask() {},
      async enqueue() {},
      async getPosition() { return 0; },
      async remove() { return removeResult; },
    };
    const progressBus = {
      emit(id: string, event: any) { progress.push({ id, ...event }); },
      on() { return () => {}; },
    };
    const cancelManager = new CancelManager();
    const orchestrator = new Orchestrator(queue as never, progressBus as never, cancelManager, store, {} as never);
    return { orchestrator, store, cancelManager, progress };
  }

  it('运行中任务：标记取消信号并返回成功（不再返回“无法取消”）', async () => {
    const { orchestrator, store, cancelManager } = build(false);
    store.save({ executionId: 'e1', input: { id: 'c1', name: 'n' }, yamlScript: '', status: 'running', progress: 0, startedAt: null, completedAt: null, duration: null, reportUrl: null, error: null, result: null, queuePosition: 0 });

    const result = await orchestrator.cancel('e1');

    expect(result.success).toBe(true);
    expect(cancelManager.isCancelled('e1')).toBe(true);
  });

  it('已结束/已取消任务：重复取消幂等成功', async () => {
    const { orchestrator, store } = build(false);
    store.save({ executionId: 'e2', input: { id: 'c1', name: 'n' }, yamlScript: '', status: 'cancelled', progress: 0, startedAt: null, completedAt: null, duration: null, reportUrl: null, error: null, result: null, queuePosition: 0 });

    const result = await orchestrator.cancel('e2');

    expect(result.success).toBe(true);
    expect(result.message).toContain('已结束');
  });

  it('排队中任务：从队列移除并直接置为 cancelled', async () => {
    const { orchestrator, store, progress } = build(true);
    store.save({ executionId: 'e3', input: { id: 'c1', name: 'n' }, yamlScript: '', status: 'queued', progress: 0, startedAt: null, completedAt: null, duration: null, reportUrl: null, error: null, result: null, queuePosition: 0 });

    const result = await orchestrator.cancel('e3');

    expect(result.success).toBe(true);
    expect(store.get('e3')?.status).toBe('cancelled');
    expect(progress.some((e) => e.type === 'cancelled')).toBe(true);
  });
});
