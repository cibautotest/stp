import yaml from 'js-yaml';
import type { Browser, BrowserContext, Page } from 'playwright';
import 'dotenv/config';
import { PlaywrightAgent } from '@midscene/web/playwright';
import type { YamlDoc, LoginMethodPayload, StepInput } from '../models/test-case.js';
import { mergeAgentTuning, applyTasksDeepLocate } from '../models/test-case.js';
import { dispatchStep, isFileOp, resolveOpType, renderStepWithRuntime, recordRuntimeOutput } from './steps-dispatch.js';
import type { ExecutionResult } from '../models/execution.js';
import type { ProgressBus } from '../progress/bus.js';
import type { CancelManager } from './cancel-manager.js';
import { logger } from '../utils/logger.js';
import path from 'node:path';
import fs from 'node:fs/promises';
import type { ApiExchangeProducer } from '../observability/kafka.js';
import { NetworkObserver } from '../observability/network-observer.js';
import { getConfig } from '../config.js';
import { hasDynamicContent, stripDynamicTag } from '../utils/dynamic-content.js';
import { DumpCollector, registerCollector } from '../recorder/dump-collector.js';
import { cacheIdFor, loginCacheIdFor } from './placeholder.js';
import { writeLoginCache, uploadLoginCacheIfChanged } from './login-cache.js';
import { deriveYamlRunStatus, isFailedYamlItem } from './yaml-status.js';
import { normalizeStepContexts, buildAiActOptions } from './step-contexts.js';
import { browserRegistry } from './browser-registry.js';
import { buildLoginPlan, errorMessageOf, OPEN_PAGE_STEP_INDEX } from './step-plan.js';
import type { StepContext } from './step-tracker.js';
import { isFormFillInstruction, parseFormFillInstruction, parseFormFillItem, runFormFill, describeFormFillFailure, visualFallbackPrompt, type FormFillAction } from './form-fill.js';

/**
 * YAML 脚本执行器
 *
 * 核心逻辑：
 *   解析原始 YAML → 提取 web/agent 配置 → 启动浏览器 → 初始化 Agent → agent.runYaml()
 *
 * 注意：报告 URL 由 Worker 层通过 ReportManager 生成，Runner 只负责执行。
 */
export class YamlRunner {
  async runNlp(
    executionId: string,
    caseId: string,
    nlp: string,
    headless: boolean,
    progressBus: ProgressBus,
    cancelManager: CancelManager,
    cacheContent?: string,
    reportFileName?: string, producer?: ApiExchangeProducer, trafficTaggingEnabled = false,
    loginMethod?: LoginMethodPayload,
    targetUrl?: string,
    cacheKey?: string,
    /** 请求里的 Midscene 调优项（深度定位 / 深度定位） */
    requestTuning?: { deepLocate?: boolean | null; replanningCycleLimit?: number | null },
    /** 步骤执行记录上下文（执行记录页签数据源） */
    stepCtx?: StepContext,
    /** NLP 模式步骤级补充上下文（key 为 nlp 非空行 0-based 序号） */
    stepContexts?: Record<string, string> | null,
    /** 统一步骤列表（唯一真相源）：有值时按 opType 分发，缺省退回按行 aiAct（存量兼容） */
    steps?: StepInput[] | null,
  ): Promise<ExecutionResult> {
    // 缓存 id：含占位符的用例按环境分片（caseId__{cacheKey}），否则沿用 caseId
    const cacheId = cacheIdFor(caseId, cacheKey);
    const cacheDir = path.resolve('midscene_run/cache');
    await fs.mkdir(cacheDir, { recursive: true });
    if (cacheContent) await fs.writeFile(path.join(cacheDir, `${cacheId}.cache.yaml`), cacheContent, 'utf8');
    const browser = await browserRegistry.launch(executionId, { headless, channel: 'chrome', chromiumSandbox: getConfig().CHROMIUM_SANDBOX, args: ['--ignore-certificate-errors', '--disable-features=HttpsUpgrades,HttpsFirstBalancedModeAutoEnable,HttpsFirstModeV2,HTTPS-FirstMode'] });
    const context = await browser.newContext({ ignoreHTTPSErrors: true }); const observer = this.createNetworkObserver(executionId, caseId, producer, trafficTaggingEnabled);
    await observer?.install(context); const page = await context.newPage();
    stepCtx?.tracker.setPage(page);
    const signal = cancelManager.signalOf(executionId);
    const onAbort = () => { void browserRegistry.closeExecution(executionId); };
    signal?.addEventListener('abort', onAbort, { once: true });
    if (signal?.aborted) {
      await browserRegistry.closeExecution(executionId);
      throw new Error('执行已取消');
    }

    // 登录阶段：非免登录方式时先执行登录（独立缓存 ID，浏览器不中断）
    const hasOpenStep = !!stepCtx?.plan.steps.some((s) => s.index === OPEN_PAGE_STEP_INDEX);
    const openStepHandledByLogin = hasOpenStep
      && !!loginMethod && loginMethod.type !== 'none' && !!loginMethod.loginUrl?.trim();
    if (loginMethod && loginMethod.type && loginMethod.type !== 'none') {
      progressBus.emit(executionId, { type: 'step_progress', subTask: '正在执行登录阶段...' });
      await this.runLoginStage(page, executionId, loginMethod, cacheKey, stepCtx);
    }

    // NLP 模式目标页面导航：NLP 本身不含网址时，先打开目标页（登录后跳转到业务地址；
    // 若目标地址即登录页则跳过，避免跳回登录页）。步骤 0 打开页面完成后立即截图上报，
    // 无需等待第一个业务步骤执行结束。
    if (targetUrl && !(loginMethod?.loginUrl && this.urlsEqual(targetUrl, loginMethod.loginUrl))) {
      progressBus.emit(executionId, { type: 'step_progress', subTask: `正在打开 ${targetUrl}` });
      const trackOpenStep = hasOpenStep && !openStepHandledByLogin;
      if (trackOpenStep) stepCtx?.tracker.start(OPEN_PAGE_STEP_INDEX);
      try {
        await page.goto(targetUrl, { waitUntil: 'domcontentloaded', timeout: 30000 });
      } catch (err) {
        if (trackOpenStep) await stepCtx?.tracker.finish(OPEN_PAGE_STEP_INDEX, 'error', err);
        throw err;
      }
      if (trackOpenStep) await stepCtx?.tracker.finish(OPEN_PAGE_STEP_INDEX, 'success');
    }

    const tuning = mergeAgentTuning(requestTuning, undefined);
    const agent = new PlaywrightAgent(page, {
      generateReport: true, reportFileName: reportFileName || executionId, cache: { id: cacheId },
      ...tuning,
    });
    // 录制：业务阶段执行期间收集每步 Locate 命中信息，并在执行当时的 DOM 上反查生成升级 selector
    const dumpCollector = new DumpCollector(page);
    agent.addDumpUpdateListener(dumpCollector.listener);
    registerCollector(executionId, dumpCollector);
    try {
      if (cancelManager.isCancelled(executionId)) return this.cancelledResult(executionId);
      progressBus.emit(executionId, { type: 'step_progress', subTask: 'Executing natural-language test instruction with Midscene...' });
      // 统一步骤列表（唯一真相源）：有 steps 时按 opType 分发；无 steps 退回下方按行 aiAct（存量兼容）
      if (steps && steps.length) {
        const stepFileState: { lastDownloadPath?: string } = {};
        const businessOffset = stepCtx?.plan.businessOffset ?? 0;
        // runtime 作用域：提取步结果写 ${runtime.*}，后续步骤执行前动态解析（Phase 3）
        const runtime: Record<string, string> = {};
        for (let si = 0; si < steps.length; si++) {
          if (cancelManager.isCancelled(executionId)) throw new Error('执行已取消');
          const rawStep = steps[si];
          const step = renderStepWithRuntime(rawStep, runtime);
          const stepIndex = stepCtx ? businessOffset + si + 1 : 0;
          const label = step.name || step.intent || resolveOpType(step);
          stepCtx?.tracker.start(stepIndex);
          progressBus.emit(executionId, { type: 'step_progress', subTask: `执行步骤: ${String(label).slice(0, 60)}` });
          try {
            let result: unknown;
            if (isFileOp(step)) {
              const handled = await this.tryCustomFileStep(page, agent, step.intent || '', progressBus, executionId, stepFileState, undefined, tuning.deepLocate);
              if (!handled) result = await dispatchStep(agent, page, step, tuning.deepLocate);
            } else {
              result = await dispatchStep(agent, page, step, tuning.deepLocate);
            }
            recordRuntimeOutput(runtime, rawStep, result);
            await stepCtx?.tracker.finish(stepIndex, 'success');
          } catch (err) {
            await stepCtx?.tracker.finish(stepIndex, 'error', err);
            throw err;
          }
        }
        return { executionId, status: 'completed', tasks: [{ name: 'Steps test', status: 'passed', steps: [] }], reportUrl: null };
      }
      // 缓存粒度控制：动态步骤（验证码/滑块/点选等每次都变）禁用 plan 缓存（缓存值必然过期），
      // 普通步骤照常读写缓存（提速）。多步指令按行拆分执行：动态行 cacheable:false，普通行正常缓存。
      // 剥离动态标签（标签只用于缓存判定，不能发给 AI——否则会被当成内容的一部分，
      // 例如 AI 把【动态】翻译成“记录不缓存”塞进输入值里）
      // 非空行（trim 后）与平台步骤序号/stepContexts 键保持一致，再剥离动态标签
      const rawLines = nlp.split(/\r?\n/).map((l) => l.trim()).filter(Boolean);
      const lines = rawLines.map((l) => stripDynamicTag(l));
      const stepContextMap = normalizeStepContexts(stepContexts);
      const fileState: { lastDownloadPath?: string } = {};
      const businessOffset = stepCtx?.plan.businessOffset ?? 0;
      const total = lines.length;
      for (let li = 0; li < total; li++) {
        if (cancelManager.isCancelled(executionId)) throw new Error('执行已取消');
        const line = lines[li];
        const rawLine = rawLines[li] || line;
        const stepContext = stepContextMap[String(li)];
        const stepIndex = stepCtx ? businessOffset + li + 1 : 0;
        stepCtx?.tracker.start(stepIndex);
        try {
          if (total > 1) {
            logger.info(li, '====================' + line + '=========================');
            progressBus.emit(executionId, { type: 'step_progress', subTask: `执行步骤: ${line.slice(0, 60)}` });
          }
          if (await this.tryFormFillLine(page, agent, line || nlp, progressBus, executionId, tuning.deepLocate)) {
            await stepCtx?.tracker.finish(stepIndex, 'success');
            continue;
          }
          if (total <= 1) {
            // 单步指令：优先识别自定义步骤（表单批量填写 / 文件），否则整条按动态与否决定缓存
            const handled = await this.tryCustomFileStep(page, agent, line || nlp, progressBus, executionId, fileState, stepContext, tuning.deepLocate);
            if (!handled) {
              const dynamic = hasDynamicContent(nlp);
              if (dynamic) {
                logger.info({ executionId, caseId }, '单步指令含动态内容，本步禁用 plan 缓存');
              }
              await agent.aiAct(line || nlp, buildAiActOptions(dynamic, stepContext, tuning.deepLocate));
            }
          } else {
            const dynamic = hasDynamicContent(rawLine);
            if (dynamic) {
              logger.info({ executionId, caseId }, '步骤含动态内容，该步禁用 plan 缓存: %s', line.slice(0, 60));
            }
            logger.info('=============== start ai act ======================');
            await agent.aiAct(line, buildAiActOptions(dynamic, stepContext, tuning.deepLocate));
          }
          await stepCtx?.tracker.finish(stepIndex, 'success');
        } catch (err) {
          await stepCtx?.tracker.finish(stepIndex, 'error', err);
          throw err;
        }
      }
      return { executionId, status: 'completed', tasks: [{ name: 'NLP test', status: 'passed', steps: [] }], reportUrl: null };
    } finally {
      signal?.removeEventListener('abort', onAbort);
      await observer?.flush();
      await agent.destroy().catch(() => {});
      await browserRegistry.closeExecution(executionId);
    }
  }

  async run(
    executionId: string,
    caseId: string,
    yamlScript: string,
    headless: boolean,
    progressBus: ProgressBus,
    cancelManager: CancelManager,
    cacheContent?: string,
    reportFileName?: string, producer?: ApiExchangeProducer, trafficTaggingEnabled = false,
    loginMethod?: LoginMethodPayload,
    targetUrl?: string,
    cacheKey?: string,
    /** 请求里的 Midscene 调优项：优先于 YAML agent: 段 */
    requestTuning?: { deepLocate?: boolean | null; replanningCycleLimit?: number | null },
    /** 步骤执行记录上下文（执行记录页签数据源） */
    stepCtx?: StepContext,
  ): Promise<ExecutionResult> {
    // 缓存 id：含占位符的用例按环境分片（caseId__{cacheKey}），否则沿用 caseId
    const cacheId = cacheIdFor(caseId, cacheKey);
    const cacheDir = path.resolve('midscene_run/cache');
    await fs.mkdir(cacheDir, { recursive: true });
    const cachePath = path.join(cacheDir, `${cacheId}.cache.yaml`);
    if (cacheContent) await fs.writeFile(cachePath, cacheContent, 'utf8');
    // 1. 解析 YAML
    const rawDoc = yaml.load(yamlScript) as YamlDoc;

    // 2. 启动浏览器（优先使用系统 Chrome，避免 Playwright 浏览器引擎缺失问题）
    const browser = await browserRegistry.launch(executionId, { headless, channel: 'chrome', chromiumSandbox: getConfig().CHROMIUM_SANDBOX, args: ['--ignore-certificate-errors', '--disable-features=HttpsUpgrades,HttpsFirstBalancedModeAutoEnable,HttpsFirstModeV2,HTTPS-FirstMode'] });
    const context = await browser.newContext({
      ignoreHTTPSErrors: true,
      viewport: {
        width: rawDoc.web?.viewportWidth ?? 1280,
        height: rawDoc.web?.viewportHeight ?? 960,
      },
      userAgent: rawDoc.web?.userAgent,
    });
    const observer = this.createNetworkObserver(executionId, caseId, producer, trafficTaggingEnabled);
    await observer?.install(context);

    // 加载 cookie
    if (rawDoc.web?.cookie) {
      await this.loadCookies(rawDoc.web.cookie, context);
    }

    const page = await context.newPage();
    stepCtx?.tracker.setPage(page);
    const signal = cancelManager.signalOf(executionId);
    const onAbort = () => { void browserRegistry.closeExecution(executionId); };
    signal?.addEventListener('abort', onAbort, { once: true });
    if (signal?.aborted) {
      await browserRegistry.closeExecution(executionId);
      throw new Error('执行已取消');
    }

    // 登录阶段：非免登录方式时先执行登录（独立缓存 ID，浏览器不中断）
    if (loginMethod && loginMethod.type && loginMethod.type !== 'none') {
      progressBus.emit(executionId, {
        type: 'step_progress',
        subTask: '正在执行登录阶段...',
      });
      await this.runLoginStage(page, executionId, loginMethod, cacheKey, stepCtx);
    }

    // 3. 从 YAML agent 段提取 Agent 初始化配置
    const agentConfig = rawDoc.agent ?? {};
    const tuning = mergeAgentTuning(requestTuning, agentConfig);
    const agentOpts: any = {
      ...tuning,
      testId: agentConfig.testId,
      groupName: agentConfig.groupName,
      groupDescription: agentConfig.groupDescription,
      generateReport: agentConfig.generateReport ?? true,
      autoPrintReportMsg: agentConfig.autoPrintReportMsg,
      reportFileName: reportFileName || agentConfig.reportFileName || executionId,
      // replanningCycleLimit / deepLocate 已由 mergeAgentTuning 合并（请求优先于 YAML）；
      // 注意 @midscene/core 1.12.2 不读取构造参数里的 deepLocate，需注入到每个 flow 动作（见下方 applyTasksDeepLocate）
      aiActContext: agentConfig.aiActContext,
      cache: {
        id: cacheId,
      },
    };

    const agent = new PlaywrightAgent(page, agentOpts);
    // 录制：业务阶段执行期间收集每步 Locate 命中信息，并在执行当时的 DOM 上反查生成升级 selector
    const dumpCollector = new DumpCollector(page);
    agent.addDumpUpdateListener(dumpCollector.listener);
    registerCollector(executionId, dumpCollector);

    try {
      // 4. 检查取消
      if (cancelManager.isCancelled(executionId)) {
        return this.cancelledResult(executionId);
      }

      // 5. 导航到目标 URL：用例测试地址（targetUrl）优先，回退 YAML 的 web.url；
      //    若与登录页相同则跳过，避免登录阶段后跳回登录页导致业务步骤失败
      const navUrl = targetUrl?.trim() || rawDoc.web?.url;
      const skipGoto = !!loginMethod?.loginUrl && !!navUrl && this.urlsEqual(navUrl, loginMethod.loginUrl);

      if (!navUrl) {
        logger.info({ executionId }, '未提供目标地址，跳过前置导航');
      } else if (skipGoto) {
        logger.info({ executionId, url: navUrl }, '目标 URL 即登录页，登录阶段后跳过重复导航');
      } else {
        progressBus.emit(executionId, {
          type: 'step_progress',
          subTask: `正在打开 ${navUrl}`,
        });

        await page.goto(navUrl, {
          waitUntil: 'domcontentloaded',
          timeout: 30000,
        });
      }

      // 6. 等待网络空闲（如果 YAML 中配置了）
      if (rawDoc.web?.waitForNetworkIdle) {
        try {
          await page.waitForLoadState('networkidle', {
            timeout: rawDoc.web.waitForNetworkIdle.timeout || 10000,
          });
        } catch {
          if (!rawDoc.web.waitForNetworkIdle.continueOnNetworkIdleError) {
            throw new Error('网络空闲等待失败');
          }
        }
      }

      // 7. 提取 tasks 段传给 runYaml（agent.runYaml 只解析 tasks 段）
      const tasksOnly = { tasks: rawDoc.tasks };
      const yamlTasks = yaml.dump(tasksOnly);

      logger.info(
        { executionId, tasks: rawDoc.tasks.length, url: rawDoc.web?.url },
        '开始执行 runYaml',
      );

      progressBus.emit(executionId, {
        type: 'step_progress',
        subTask: '正在执行 YAML 任务流...',
      });

      // 8. 逐任务执行 runYaml（含自定义步骤时任务内分段执行）：
      //    每任务结束截图并上报步骤状态（执行记录页签数据源）
      //    Midscene 1.12.2 只在动作级读取 deepLocate，先把调优值注入每个定位类 flow 动作
      const rawTasks = Array.isArray(rawDoc.tasks) ? applyTasksDeepLocate(rawDoc.tasks, tuning.deepLocate) : [];
      const taskRunResults: any[] = [];
      const businessOffset = stepCtx?.plan.businessOffset ?? 0;
      const taskFileState: { lastDownloadPath?: string } = {};

      for (let ti = 0; ti < rawTasks.length; ti++) {
        const task = rawTasks[ti];
        const stepIndex = stepCtx ? businessOffset + ti + 1 : 0;
        stepCtx?.tracker.start(stepIndex);
        let finished = false;
        try {
          if (cancelManager.isCancelled(executionId)) throw new Error('执行已取消');
          const taskResults = await this.runSingleTask(agent, page, task as any, executionId, progressBus, taskFileState, tuning.deepLocate);
          const failed = taskResults.some((it) => isFailedYamlItem(it));
          if (failed) {
            const failedItem = taskResults.find((it) => isFailedYamlItem(it)) || {};
            taskRunResults.push({ ...failedItem, name: task.name || `任务${ti + 1}`, status: 'failed' });
            await stepCtx?.tracker.finish(stepIndex, 'error', '任务执行失败');
            finished = true;
            if (!(task as any).continueOnError) throw new Error(`任务执行失败: ${task.name || ti + 1}`);
          } else {
            taskRunResults.push({
              name: task.name || `任务${ti + 1}`,
              status: 'passed',
              steps: taskResults.flatMap((it: any) => (Array.isArray(it?.steps) ? it.steps : [])),
            });
            await stepCtx?.tracker.finish(stepIndex, 'success');
            finished = true;
          }
        } catch (err) {
          if (!finished) await stepCtx?.tracker.finish(stepIndex, 'error', err);
          throw err;
        }
      }
      const runResult: any = { result: taskRunResults };

      logger.info({ executionId, runResult }, 'runYaml 执行完成');

      // 9. 收集结果（reportUrl 由 Worker 层填充）
      const tasks = this.buildTaskResults(runResult, rawDoc);
      const status = deriveYamlRunStatus(runResult);
      if (status === 'failed') {
        logger.warn({ executionId, tasks }, 'YAML 任务流存在失败项，判定为失败');
      }

      return {
        executionId,
        status,
        tasks,
        reportUrl: null,
      };
    } finally {
      signal?.removeEventListener('abort', onAbort);
      await observer?.flush();
      await agent.destroy().catch(() => {});
      await browserRegistry.closeExecution(executionId);
    }
  }

  /** 单个 YAML task 执行：无自定义步骤时整任务交给 Midscene；含自定义步骤时分段执行 */
  private async runSingleTask(
    agent: PlaywrightAgent,
    page: Page,
    task: any,
    executionId: string,
    progressBus: ProgressBus,
    /** 跨 task 复用的下载文件状态（task 间 下载 → assertFile 依赖） */
    state: { lastDownloadPath?: string } = {},
    /** Midscene 深度定位（注入到自定义步骤内部的 aiAct 调用） */
    deepLocate?: boolean,
  ): Promise<any[]> {
    const flow: any[] = Array.isArray(task?.flow) ? task.flow : [];
    const hasCustom = flow.some((it: any) => this.isCustomStep(it));
    if (!hasCustom) {
      const r: any = await agent.runYaml(yaml.dump({ tasks: [task] }));
      if (!r?.result) return [];
      return Array.isArray(r.result) ? r.result : [r.result];
    }
    const results: any[] = [];
    let segment: any[] = [];
    const flushSegment = async () => {
      if (segment.length === 0) return;
      const segYaml = yaml.dump({ tasks: [{ name: task.name, flow: segment }] });
      const r: any = await agent.runYaml(segYaml);
      if (r?.result) results.push(...(Array.isArray(r.result) ? r.result : [r.result]));
      segment = [];
    };
    for (const item of flow) {
      if (this.isCustomStep(item)) {
        await flushSegment();
        await this.executeYamlFileStep(page, agent, item, progressBus, executionId, state, deepLocate);
      } else {
        segment.push(item);
      }
    }
    await flushSegment();
    return results;
  }

  // ── 自定义步骤（文件上传 / 下载 / 断言、表单批量填写） ─────────────

  /** flow 项是否为引擎自定义步骤（不由 Midscene runYaml 直接执行） */
  private isCustomStep(item: any): boolean {
    return !!item && typeof item === 'object'
      && ('uploadFile' in item || 'downloadFile' in item || 'assertFile' in item || 'formFill' in item);
  }

  /**
   * NLP 行级表单批量填写识别：以"批量填写："开头的行按结构化任务在当前页面执行，返回 true；
   * 其它行返回 false，走后续自定义文件步骤或普通 aiAct。
   * 能唯一匹配的字段都会填完；有待确认字段时抛错并列出已填写项和待确认项（不盲目继续）。
   */
  private async tryFormFillLine(page: Page, agent: PlaywrightAgent, line: string, progressBus: ProgressBus, executionId: string, deepLocate?: boolean): Promise<boolean> {
    if (!isFormFillInstruction(line)) {
      // 批量填写被拆成了多行：续行（输入[...] / 勾选[...] …）不带前缀，交给 Midscene 去填等于绕过了结构化任务，直接报错提示合并
      if (/^\s*(?:[【\[]动态[】\]]\s*)?(输入|选择|勾选|取消勾选|单选)\[[^\]]+\]/.test(line)) {
        throw new Error(`formFill 步骤描述缺少「批量填写：」前缀：${line}（同一步的多个字段请写在同一行，用「；」分隔）`);
      }
      return false;
    }
    await this.runFormFillStep(page, parseFormFillInstruction(line), progressBus, executionId, agent, deepLocate);
    return true;
  }

  /**
   * 在当前页面执行表单批量填写。页面上匹配不到控件的字段（包括要点开再选的自定义下拉框）
   * 改由 Midscene 视觉操作完成；视觉操作也没完成的字段才让这一步失败。
   */
  private async runFormFillStep(
    page: Page, actions: FormFillAction[], progressBus: ProgressBus, executionId: string, agent: PlaywrightAgent, deepLocate?: boolean,
  ): Promise<void> {
    progressBus.emit(executionId, { type: 'step_progress', subTask: `批量填写 ${actions.length} 个字段...` });
    const result = await runFormFill(page, actions, {
      visualFallback: async (pending) => {
        const prompt = visualFallbackPrompt(pending);
        progressBus.emit(executionId, { type: 'step_progress', subTask: `批量填写：${pending.field} 改用 Midscene 视觉操作` });
        logger.info({ executionId, field: pending.field, reason: pending.reason, prompt }, 'formFill 字段回退到 Midscene 视觉操作');
        const opts = buildAiActOptions(false, undefined, deepLocate);
        if (opts) await agent.aiAct(prompt, opts);
        else await agent.aiAct(prompt);
        return true;
      },
    });
    logger.info({ executionId, filled: result.filled, pending: result.pending, durationMs: result.durationMs }, 'formFill 执行完成');
    if (result.pending.length > 0) throw new Error(describeFormFillFailure(result));
    progressBus.emit(executionId, { type: 'step_progress', subTask: `批量填写完成：已填写 ${result.filled.length} 个字段` });
  }

  /**
   * NLP 行级自定义文件步骤识别。命中则执行并返回 true，否则返回 false 走普通 aiAct。
   * 支持的规范步骤（标准化 prompt 教学格式）：
   *   上传文件 C:\path\file.pdf 到上传控件   → aiAct + fileChooserAccept
   *   下载xx文件 / 点击下载                  → waitForEvent('download') + saveAs
   *   断言下载文件内容包含"xx" / 断言文件名包含"xx" → 读取并断言
   */
  private async tryCustomFileStep(
    page: Page,
    agent: PlaywrightAgent,
    line: string,
    progressBus: ProgressBus,
    executionId: string,
    state: { lastDownloadPath?: string },
    context?: string,
    deepLocate?: boolean,
  ): Promise<boolean> {
    // 上传文件
    const uploadMatch = line.match(/上传文件[：:\s]+['"]?([^\s，,'"]+)['"]?/);
    if (uploadMatch) {
      const filePath = uploadMatch[1];
      const resolved = path.isAbsolute(filePath) ? filePath : path.resolve(filePath);
      try {
        await fs.access(resolved);
      } catch {
        throw new Error(`上传文件不存在: ${resolved}`);
      }
      progressBus.emit(executionId, { type: 'step_progress', subTask: `上传文件: ${path.basename(resolved)}` });
      logger.info({ executionId, filePath: resolved }, '执行上传步骤');
      // 双机制覆盖：
      //  fileChooserAccept —— 预注册文件，原生文件选择框弹出时自动填充（QQ邮箱附件按钮场景）
      //  fileChooserAllowedDir —— 允许 AI 在规划中主动调用 RegisterFileChooserAccept 动作从该目录选文件
      await agent.aiAct(line, {
        fileChooserAccept: resolved,
        fileChooserAllowedDir: path.dirname(resolved),
        ...(context && context.trim() ? { context: context.trim() } : {}),
        ...(typeof deepLocate === 'boolean' ? { deepLocate } : {}),
      } as any);
      return true;
    }

    // 下载文件（点击触发下载）
    if (/^下载|点击下载|下载文件/.test(line)) {
      progressBus.emit(executionId, { type: 'step_progress', subTask: `执行下载: ${line.slice(0, 50)}` });
      const downloadDir = path.resolve('midscene_run/downloads');
      await fs.mkdir(downloadDir, { recursive: true });
      const downloadPromise = page.waitForEvent('download', { timeout: 60000 }).catch(() => null);
      await agent.aiAct(line, buildAiActOptions(false, context, deepLocate));
      const download = await downloadPromise;
      if (!download) {
        logger.warn({ executionId }, '下载步骤未捕获到 download 事件（可能目标不是下载链接）');
        return true; // 不视为失败：目标可能通过弹窗/新页签完成
      }
      const savePath = path.join(downloadDir, download.suggestedFilename());
      await download.saveAs(savePath);
      state.lastDownloadPath = savePath;
      logger.info({ executionId, savePath }, '文件已下载');
      progressBus.emit(executionId, { type: 'step_progress', subTask: `文件已下载: ${download.suggestedFilename()}` });
      return true;
    }

    // 断言文件（读取并断言内容/标题）
    if (/(断言|验证).{0,8}文件/.test(line)) {
      const target = await this.resolveAssertTarget(line, state);
      const content = await fs.readFile(target, 'utf8').catch(() => {
        throw new Error(`无法读取文件内容: ${target}（暂支持文本类文件）`);
      });
      const fileName = path.basename(target);
      const containsMatch = line.match(/内容[中里]?包含["'“”]([^"'“”]+)["'“”]/) || line.match(/包含["'“”]([^"'“”]+)["'“”]/);
      const titleMatch = line.match(/(?:文件名|标题)[中里]?包含["'“”]([^"'“”]+)["'“”]/);
      if (titleMatch && !fileName.includes(titleMatch[1])) {
        throw new Error(`断言失败: 文件名 "${fileName}" 不包含 "${titleMatch[1]}"`);
      }
      if (containsMatch && !content.includes(containsMatch[1])) {
        throw new Error(`断言失败: 文件内容不包含 "${containsMatch[1]}"（文件: ${fileName}，大小 ${content.length} 字符）`);
      }
      if (!containsMatch && !titleMatch) {
        // 无具体断言目标：交由 AI 对文件内容断言
        const summary = content.slice(0, 4000);
        const verdict = await agent.aiAssert(`以下文件(${fileName})内容满足描述"${line}"。文件内容：\n${summary}`).catch((e: any) => ({ pass: false, message: String(e) })) as any;
        if (verdict && verdict.pass === false) {
          throw new Error(`AI 断言失败: ${verdict.message || line}`);
        }
      }
      logger.info({ executionId, target }, '文件断言通过');
      progressBus.emit(executionId, { type: 'step_progress', subTask: `文件断言通过: ${fileName}` });
      return true;
    }

    return false;
  }

  /** 解析断言目标文件：行内显式路径 > 上一步下载的文件 */
  private async resolveAssertTarget(line: string, state: { lastDownloadPath?: string }): Promise<string> {
    const pathMatch = line.match(/['"]?([A-Za-z]:\\[^\s，,'"]+|[^\s，,'"]+\.(txt|csv|json|log|md|html|xml|yaml|yml|pdf|xlsx?|docx?))['"]?/i);
    if (pathMatch) {
      const p = pathMatch[1];
      const resolved = path.isAbsolute(p) ? p : path.resolve('midscene_run/downloads', p);
      try { await fs.access(resolved); return resolved; } catch { /* fall through */ }
    }
    if (state.lastDownloadPath) return state.lastDownloadPath;
    throw new Error('断言文件步骤缺少目标：未指定文件路径，且本次执行尚未下载任何文件');
  }

  /**
   * YAML 模式：任务流分段执行（自定义步骤拆分 runYaml 段）
   */
  private async runTasksWithCustomSteps(
    agent: PlaywrightAgent,
    page: Page,
    rawDoc: YamlDoc,
    executionId: string,
    progressBus: ProgressBus,
  ): Promise<any[]> {
    const state: { lastDownloadPath?: string } = {};
    const results: any[] = [];

    for (const task of rawDoc.tasks) {
      const flow: any[] = task.flow || [];
      let segment: any[] = [];

      const flushSegment = async () => {
        if (segment.length === 0) return;
        const segYaml = yaml.dump({ tasks: [{ name: task.name, flow: segment }] });
        const r: any = await agent.runYaml(segYaml);
        if (r?.result) results.push(...(Array.isArray(r.result) ? r.result : [r.result]));
        segment = [];
      };

      for (const item of flow) {
        if (this.isCustomStep(item)) {
          await flushSegment();
          await this.executeYamlFileStep(page, agent, item, progressBus, executionId, state);
        } else {
          segment.push(item);
        }
      }
      await flushSegment();
    }
    return results;
  }

  /** YAML 自定义步骤执行 */
  private async executeYamlFileStep(
    page: Page,
    agent: PlaywrightAgent,
    item: any,
    progressBus: ProgressBus,
    executionId: string,
    state: { lastDownloadPath?: string },
    deepLocate?: boolean,
  ): Promise<void> {
    if ('formFill' in item) {
      await this.runFormFillStep(page, parseFormFillItem(item), progressBus, executionId, agent, deepLocate);
      return;
    }
    if ('uploadFile' in item) {
      const file = String(item.file || '');
      const resolved = path.isAbsolute(file) ? file : path.resolve(file);
      try { await fs.access(resolved); } catch { throw new Error(`uploadFile 文件不存在: ${resolved}`); }
      progressBus.emit(executionId, { type: 'step_progress', subTask: `上传文件: ${path.basename(resolved)}` });
      await agent.aiAct(`点击${item.uploadFile}`, {
        fileChooserAccept: resolved,
        fileChooserAllowedDir: path.dirname(resolved),
        ...(typeof deepLocate === 'boolean' ? { deepLocate } : {}),
      } as any);
      return;
    }
    if ('downloadFile' in item) {
      const downloadDir = path.resolve('midscene_run/downloads');
      await fs.mkdir(downloadDir, { recursive: true });
      const downloadPromise = page.waitForEvent('download', { timeout: 60000 }).catch(() => null);
      const dlOpts = buildAiActOptions(false, undefined, deepLocate);
      if (dlOpts) await agent.aiAct(`点击${item.downloadFile}`, dlOpts);
      else await agent.aiAct(`点击${item.downloadFile}`);
      const download = await downloadPromise;
      if (!download) throw new Error('downloadFile 步骤未捕获到下载事件');
      const saveName = String(item.file || download.suggestedFilename());
      const savePath = path.join(downloadDir, saveName);
      await download.saveAs(savePath);
      state.lastDownloadPath = savePath;
      progressBus.emit(executionId, { type: 'step_progress', subTask: `文件已下载: ${saveName}` });
      return;
    }
    // assertFile
    const targetName = String(item.assertFile || '');
    let target = path.isAbsolute(targetName) ? targetName : path.resolve('midscene_run/downloads', targetName);
    try { await fs.access(target); } catch {
      if (state.lastDownloadPath) target = state.lastDownloadPath;
      else throw new Error(`assertFile 文件不存在: ${target}`);
    }
    const fileName = path.basename(target);
    if (item.titleContains && !fileName.includes(String(item.titleContains))) {
      throw new Error(`断言失败: 文件名 "${fileName}" 不包含 "${item.titleContains}"`);
    }
    if (item.contains) {
      const content = await fs.readFile(target, 'utf8').catch(() => {
        throw new Error(`无法读取文件内容: ${target}（暂支持文本类文件）`);
      });
      if (!content.includes(String(item.contains))) {
        throw new Error(`断言失败: 文件内容不包含 "${item.contains}"（文件: ${fileName}）`);
      }
    }
    progressBus.emit(executionId, { type: 'step_progress', subTask: `文件断言通过: ${fileName}` });
  }

  /**
   * 动态内容检测（共享工具，与录制器保持一致判定）：
   * 命中即禁用本次 aiAct 的 plan 缓存——plan 缓存固化的是 AI 规划时识别的具体值
   * （如验证码文本 "Na 47Jg"），重放必然过期；禁用后 AI 每次执行重新识别。
   */
  private hasDynamicContent(text: string): boolean {
    return hasDynamicContent(text);
  }

  /**
   * URL 规范化比较：忽略协议差异、末尾斜杠与 hash（CODE runner 复用）
   */
  urlsEqual(a: string, b: string): boolean {
    const normalize = (u: string) =>
      u.trim().replace(/^https?:\/\//i, '').replace(/#.*$/, '').replace(/\/+$/, '').toLowerCase();
    return normalize(a) === normalize(b);
  }

  /**
   * 登录阶段：以独立缓存 ID 执行登录 YAML（首次 AI 生成缓存，后续命中），
   * 执行完成后浏览器保持打开，供后续业务步骤继续使用。
   * （public：CODE 模式 runner 复用同一登录阶段，保持登录缓存语义）
   */
  async runLoginStage(
    page: Page,
    executionId: string,
    lm: LoginMethodPayload,
    cacheKey?: string,
    stepCtx?: StepContext,
  ): Promise<void> {
    // 登录缓存 id：含占位符的登录方式按环境分片（login_{id}__{cacheKey}），否则沿用 login_{id}
    const loginCacheId = loginCacheIdFor(lm.id, cacheKey);
    logger.info({ executionId, loginMethodId: lm.id, type: lm.type, cacheId: loginCacheId }, '开始登录阶段');

    // 平台下发的登录缓存先落盘，登录阶段 Agent 创建后即可命中（纳管节点上的容器没有本地缓存文件）
    if (await writeLoginCache(lm.id, lm.cacheContent, process.cwd(), cacheKey)) {
      logger.info({ executionId, loginMethodId: lm.id, cacheId: loginCacheId }, '已写入平台下发的登录缓存');
    }

    const loginAgent = new PlaywrightAgent(page, {
      generateReport: false,
      cache: { id: loginCacheId },
    });

    // 登录步骤与步骤计划共用同一构建函数，保证顺序与数量一致（登录步骤序号 1..k）
    const loginPlan = buildLoginPlan(lm);
    const trackOpenStep = !!stepCtx?.plan.steps.some((s) => s.index === OPEN_PAGE_STEP_INDEX);
    try {
      if (lm.loginUrl) {
        if (trackOpenStep) stepCtx?.tracker.start(OPEN_PAGE_STEP_INDEX);
        try {
          await page.goto(lm.loginUrl, { waitUntil: 'domcontentloaded', timeout: 30000 });
        } catch (err) {
          if (trackOpenStep) await stepCtx?.tracker.finish(OPEN_PAGE_STEP_INDEX, 'error', err);
          throw err;
        }
        // 打开登录页后立即截图上报步骤 0，再执行第一个登录步骤
        if (trackOpenStep) await stepCtx?.tracker.finish(OPEN_PAGE_STEP_INDEX, 'success');
      }
      for (let i = 0; i < loginPlan.steps.length; i++) {
        const step = loginPlan.steps[i];
        const stepIndex = i + 1;
        stepCtx?.tracker.start(stepIndex);
        try {
          if (step.flowItem !== undefined) {
            const stepYaml = yaml.dump({ tasks: [{ name: step.taskName || '登录', flow: [step.flowItem] }] });
            await loginAgent.runYaml(stepYaml);
          } else if (loginPlan.legacyYaml) {
            await loginAgent.runYaml(loginPlan.legacyYaml);
          }
          await stepCtx?.tracker.finish(stepIndex, 'success');
        } catch (err) {
          await stepCtx?.tracker.finish(stepIndex, 'error', errorMessageOf(err));
          throw err;
        }
      }
      logger.info({ executionId, loginMethodId: lm.id, cacheId: loginCacheId }, '登录阶段执行成功');
      // 回调平台更新缓存状态（异步，不阻塞主流程）
      this.reportLoginCacheStatus(lm.id, 'cached').catch(() => {});
      // 登录缓存内容有变化时回传平台保存（只在登录成功后做；失败时磁盘上可能是半成品缓存）
      this.uploadLoginCache(lm, cacheKey).catch(() => {});
    } catch (err) {
      logger.error({ executionId, loginMethodId: lm.id, err }, '登录阶段执行失败');
      throw new Error(`登录阶段执行失败: ${(err as Error).message}`);
    } finally {
      await loginAgent.destroy().catch(() => {});
    }
  }

  /**
   * 构建登录 YAML：优先使用预生成的 yamlScript；
   * 否则按 账号/密码/补充步骤 模板拼接。
   * 补充步骤中以 [动态] 开头的行 → 该步骤标记 cacheable: false（验证码等动态内容不缓存）。
   */
  private buildLoginYaml(lm: LoginMethodPayload): string {
    if (lm.yamlScript && lm.yamlScript.trim()) {
      const doc = yaml.load(lm.yamlScript) as any;
      if (doc?.tasks) return yaml.dump({ tasks: doc.tasks });
      return lm.yamlScript;
    }

    const esc = (s?: string) => (s ?? '').replace(/'/g, "''");
    const lines: string[] = ['tasks:', '  - name: 登录', '    flow:'];
    lines.push(`      - aiInput: '${esc(lm.username)}'`);
    lines.push('        locate: 账号或用户名输入框');
    lines.push(`      - aiInput: '${esc(lm.password)}'`);
    lines.push('        locate: 密码输入框');

    if (lm.stepsNlp) {
      for (const raw of lm.stepsNlp.split('\n')) {
        const s = raw.trim();
        if (!s) continue;
        const dynamic = s.startsWith('[动态]');
        const text = dynamic ? s.slice(4).trim() : s;
        lines.push(`      - aiAct: '${esc(text)}'`);
        if (dynamic) lines.push('        cacheable: false');
      }
    }

    lines.push("      - aiAct: '点击登录按钮，完成登录'");
    // 等待登录跳转完成，避免业务步骤在页面加载中执行（查询类步骤永不缓存，不影响登录缓存复用）
    lines.push("      - aiWaitFor: '登录已完成，页面已进入登录后的主界面'");
    return lines.join('\n');
  }

  /**
   * 登录成功后把发生变化的登录缓存回传平台；回传失败只告警，不影响执行结果。
   */
  private async uploadLoginCache(lm: LoginMethodPayload, cacheKey?: string): Promise<void> {
    await uploadLoginCacheIfChanged({ loginMethodId: lm.id, carried: lm.cacheContent, cacheKey });
  }

  /**
   * 回调平台更新登录方式的缓存状态
   */
  private async reportLoginCacheStatus(loginMethodId: string, status: 'cached' | 'uncached'): Promise<void> {
    const base = getConfig().PLATFORM_BASE_URL;
    try {
      await fetch(`${base}/api/platform/login-methods/${encodeURIComponent(loginMethodId)}/cache-status`, {
        method: 'PUT',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ status }),
      });
      logger.info({ loginMethodId, status }, '登录方式缓存状态已回调');
    } catch (err) {
      logger.warn({ loginMethodId, status, err }, '登录方式缓存状态回调失败（忽略）');
    }
  }

  /**
   * 从 runYaml 返回结果构建 TaskResult[]
   */
  private buildTaskResults(runResult: any, rawDoc: YamlDoc): Array<{
    name: string;
    status: 'passed' | 'failed';
    steps: Array<{
      index: number;
      type: string;
      status: 'passed' | 'failed';
      duration: number;
      error?: string;
    }>;
  }> {
    if (!runResult) {
      return rawDoc.tasks.map((task, i) => ({
        name: task.name || `任务${i + 1}`,
        status: 'passed' as const,
        steps: [],
      }));
    }

    if (Array.isArray(runResult.result)) {
      return runResult.result.map((taskResult: any, i: number) => ({
        name: taskResult.name || rawDoc.tasks[i]?.name || `任务${i + 1}`,
        status: (taskResult.status || 'passed') as 'passed' | 'failed',
        steps: Array.isArray(taskResult.steps)
          ? taskResult.steps.map((step: any, si: number) => ({
              index: si + 1,
              type: step.type || 'unknown',
              status: (step.status || 'passed') as 'passed' | 'failed',
              duration: step.duration || 0,
              error: step.error,
            }))
          : [],
      }));
    }

    return rawDoc.tasks.map((task, i) => ({
      name: task.name || `任务${i + 1}`,
      status: 'passed' as const,
      steps: [],
    }));
  }

  // ── 工具方法 ──

  private async loadCookies(
    cookiePath: string,
    context: BrowserContext,
  ): Promise<void> {
    try {
      const fs = await import('node:fs/promises');
      const raw = await fs.readFile(cookiePath, 'utf-8');
      const cookies = JSON.parse(raw);
      await context.addCookies(cookies);
      logger.info({ cookiePath }, '已加载 cookie');
    } catch (err) {
      logger.warn({ cookiePath, err }, '加载 cookie 失败，忽略');
    }
  }

  private cancelledResult(executionId: string): ExecutionResult {
    return {
      executionId,
      status: 'failed',
      tasks: [],
      reportUrl: null,
    };
  }

  createNetworkObserver(
    executionId: string,
    caseId: string,
    producer?: ApiExchangeProducer,
    trafficTaggingEnabled = false,
  ): NetworkObserver | undefined {
    return producer || trafficTaggingEnabled || getConfig().OBSERVABILITY_ENABLED
      ? new NetworkObserver(executionId, caseId, producer, trafficTaggingEnabled)
      : undefined;
  }
}
