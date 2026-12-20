import { describe, expect, it } from 'vitest';
import { Orchestrator } from '../src/core/orchestrator.js';
import { ExecutionStore } from '../src/store/execution-store.js';

function build(race = false) {
  const store = new ExecutionStore();
  let handler: ((task: any) => Promise<void>) | undefined;
  let enqueued: any;
  const queue = {
    onTask(h: (task: any) => Promise<void>) { handler = h; },
    async enqueue(task: any) {
      enqueued = task;
      // 模拟 Worker 抢先开始执行：入队后记录已被置为运行中
      if (race && store.get(task.executionId)) {
        store.save({ ...store.get(task.executionId)!, status: 'running' });
      }
    },
    async getPosition() { return 1; },
    async remove() { return false; },
  };
  const progressBus = { emit() {}, on() { return () => {}; } };
  const orchestrator = new Orchestrator(queue as never, progressBus as never, {} as never, store, {} as never);
  return { orchestrator, store, enqueued: () => enqueued };
}

describe('Orchestrator 报告写盘文件名', () => {
  it('入队前把报告写盘文件名记到执行记录上，且与队列任务一致', async () => {
    const { orchestrator, store, enqueued } = build();
    const { executionId } = await orchestrator.executeAsync({ id: 'case-1', name: '本地回归-1', nlp: '打开页面' } as never);
    expect(store.get(executionId)?.reportFileName).toBe(enqueued().reportFileName);
    expect(store.get(executionId)?.reportFileName).toMatch(/^本地回归-1-\d{14}$/);
  });

  it('推送排队位次时不会用旧记录覆盖 Worker 已写入的状态', async () => {
    const { orchestrator, store } = build(true);
    const { executionId } = await orchestrator.executeAsync({ id: 'case-1', name: '本地回归-2', nlp: '打开页面' } as never);
    expect(store.get(executionId)?.status).toBe('running');
    expect(store.get(executionId)?.queuePosition).toBe(1);
    expect(store.get(executionId)?.reportFileName).toMatch(/^本地回归-2-\d{14}$/);
  });
});
