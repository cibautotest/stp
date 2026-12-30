import type { TestCaseInput } from '../models/test-case.js';
import type { ExecutionRecord } from '../models/execution.js';
import type { QueueTask } from '../queue/interface.js';
import type { AppConfig } from '../config.js';

type TaskDefaults = Pick<AppConfig, 'EXECUTION_TIMEOUT_MS' | 'BROWSER_HEADLESS' | 'OBSERVABILITY_ENABLED'>;

/** 报告写盘文件名：<用例名>-<yyyyMMddHHmmss>，非法字符替换为下划线 */
export function reportFileName(name: string): string {
  const stamp = new Date().toISOString().replace(/[-:TZ.]/g, '').slice(0, 14);
  const safeName = (name || '')
    .replace(/[\\/:*?"<>|\r\n\t]+/g, '_')
    .trim()
    .slice(0, 80) || 'test-case';
  return `${safeName}-${stamp}`;
}

export function createExecutionRecord(
  executionId: string,
  input: Pick<TestCaseInput, 'id' | 'name' | 'yamlScript'>,
): ExecutionRecord {
  return {
    executionId,
    input: { id: input.id, name: input.name },
    yamlScript: input.yamlScript ?? '',
    status: 'pending',
    progress: 0,
    startedAt: null,
    completedAt: null,
    duration: null,
    reportUrl: null,
    error: null,
    result: null,
    queuePosition: -1,
  };
}

/** 用例输入 → 队列任务（HTTP 异步执行与作业模式共用；缺省值取自配置） */
export function toQueueTask(executionId: string, input: TestCaseInput, config: TaskDefaults): QueueTask {
  return {
    executionId,
    caseId: input.id,
    name: input.name,
    yamlScript: input.yamlScript ?? '',
    nlp: input.nlp,
    timeout: input.timeout ?? config.EXECUTION_TIMEOUT_MS,
    headless: input.headless ?? config.BROWSER_HEADLESS,
    cacheContent: input.cacheContent,
    reportFileName: reportFileName(input.name),
    executionMode: input.executionMode ?? 'NLP',
    script: input.script,
    screenshotMode: input.screenshotMode,
    trafficTaggingEnabled: input.trafficTaggingEnabled ?? config.OBSERVABILITY_ENABLED,
    kafkaConfig: input.kafkaConfig,
    loginMethod: input.loginMethod,
    executionModel: input.executionModel,
    targetUrl: input.targetUrl,
    stepContexts: input.stepContexts ?? undefined,
    steps: input.steps ?? undefined,
    params: input.params,
    cacheKey: input.cacheKey,
    deepLocate: input.deepLocate,
    replanningCycleLimit: input.replanningCycleLimit,
    reportId: input.reportId ?? undefined,
    executionConcurrency: input.executionConcurrency ?? undefined,
    serialGroupKey: input.serialGroupKey ?? undefined,
  };
}
