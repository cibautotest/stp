package com.smarttesting.platform.service;

import com.smarttesting.platform.entity.AiConfig;
import com.smarttesting.platform.entity.Environment;
import com.smarttesting.platform.entity.ExecutionRecord;
import com.smarttesting.platform.entity.LoginMethod;
import com.smarttesting.platform.entity.TestCase;
import com.smarttesting.platform.mapper.ExecutionRecordMapper;
import com.smarttesting.platform.util.CaseContentDigest;
import com.smarttesting.platform.util.PlaceholderScanner;
import com.smarttesting.platform.model.CaseExecutionConfig;
import com.smarttesting.platform.model.ExecuteRequest;
import com.smarttesting.platform.model.FinalScriptPreview;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 用例执行服务
 * 负责已有用例的执行：将 nlp/yamlFlow/url 组装后提交到 Execute Service
 */
@Service
public class CaseExecutionService {

    private static final Logger log = LoggerFactory.getLogger(CaseExecutionService.class);

    @Resource
    private TestCaseService testCaseService;

    @Resource
    private ExecutionDispatcher executionDispatcher;

    @Resource
    private ExecutionRecordMapper executionRecordMapper;

    @Resource
    private ProjectExecutionSettingsService projectExecutionSettingsService;

    @Resource
    private LoginMethodService loginMethodService;

    @Resource
    private AiConfigService aiConfigService;

    @Resource
    private EnvironmentService environmentService;

    @Resource
    private ParameterService parameterService;

    @Resource
    private CaseContentHasher caseContentHasher;

    @Resource
    private StepExpander stepExpander;

    /**
     * 执行已有用例（异步），返回 executionId
     *
     * @param caseId     用例ID
     * @param customYaml 自定义 YAML（可选，不传则使用用例存储的 yamlFlow）
     * @return executionId
     */
    public String execute(String caseId, String customYaml) {
        return execute(caseId, customYaml, null, null);
    }

    /**
     * 执行已有用例（异步），支持批量执行时附带 batchId
     *
     * @param caseId     用例ID
     * @param customYaml 自定义 YAML（可选）
     * @param batchId    批次ID（可选）
     * @return executionId
     */
    public String execute(String caseId, String customYaml, String batchId) {
        return execute(caseId, customYaml, batchId, null);
    }

    /**
     * 执行已有用例（异步），支持指定 headless 模式
     *
     * @param caseId     用例ID
     * @param customYaml 自定义 YAML（可选）
     * @param batchId    批次ID（可选）
     * @param headless   是否无头模式（null 则默认 true）
     * @return executionId
     */
    public String execute(String caseId, String customYaml, String batchId, Boolean headless) {
        return execute(caseId, customYaml, batchId, headless, null);
    }

    public String execute(String caseId, String customYaml, String batchId, Boolean headless, Long userId) {
        return execute(caseId, customYaml, batchId, headless, userId, null);
    }

    public String execute(String caseId, String customYaml, String batchId, Boolean headless, Long userId, String executionMode) {
        return execute(caseId, customYaml, batchId, headless, userId, executionMode, null);
    }

    /** 测试计划执行：批次归入计划，并带上计划用例总数（收尾时回写计划结果） */
    public String execute(String caseId, String customYaml, String batchId, Boolean headless, Long userId, String executionMode,
                          ExecutionOptions options, String planId, Integer planTotal) {
        return executeInternal(caseId, customYaml, batchId, headless, userId, executionMode, options, planId, planTotal,
                null, null, null, null);
    }

    /** 计划/定时任务执行：使用预创建的报告（pending），携带执行方式与所属计划报告 */
    public String executeWithReport(String caseId, String customYaml, String batchId, Boolean headless, Long userId, String executionMode,
                                    ExecutionOptions options, String planId, Integer planTotal,
                                    Long reportId, Long planReportId, String triggerType) {
        return executeWithReport(caseId, customYaml, batchId, headless, userId, executionMode, options, planId, planTotal,
                reportId, planReportId, triggerType, null);
    }

    /**
     * 计划执行入口：额外携带测试计划执行配置 JSON。
     * 计划有执行配置时覆盖用例自己的执行配置；无配置时沿用用例自身配置。
     */
    public String executeWithReport(String caseId, String customYaml, String batchId, Boolean headless, Long userId, String executionMode,
                                    ExecutionOptions options, String planId, Integer planTotal,
                                    Long reportId, Long planReportId, String triggerType, String planExecutionConfig) {
        return executeInternal(caseId, customYaml, batchId, headless, userId, executionMode, options, planId, planTotal,
                reportId, planReportId, triggerType, planExecutionConfig);
    }

    /**
     * 执行已有用例（异步），可指定环境与参数覆盖。
     *
     * @param options 环境 ID（空 → 项目当前环境）与参数覆盖值（null / 空串 = 不覆盖）；null 等价于无覆盖
     */
    public String execute(String caseId, String customYaml, String batchId, Boolean headless, Long userId, String executionMode,
                          ExecutionOptions options) {
        return executeInternal(caseId, customYaml, batchId, headless, userId, executionMode, options, null, null,
                null, null, null, null);
    }

    private String executeInternal(String caseId, String customYaml, String batchId, Boolean headless, Long userId, String executionMode,
                                   ExecutionOptions options, String planId, Integer planTotal,
                                   Long reportId, Long planReportId, String reportTriggerType, String planExecutionConfig) {
        TestCase testCase = testCaseService.getById(caseId);
        if (testCase == null) {
            throw new IllegalArgumentException("用例不存在: " + caseId);
        }

        // 执行配置：测试计划有配置时覆盖用例自己的配置；计划无配置时沿用用例自身配置。
        // 存量用例无配置时为 null，保持原有执行语义；有配置时作为未显式传参项的默认值。
        CaseExecutionConfig planConfig = CaseExecutionConfig.parse(planExecutionConfig);
        CaseExecutionConfig executionConfig = planConfig != null
                ? CaseExecutionConfig.effective(planExecutionConfig, false)
                : CaseExecutionConfig.parse(testCase.getExecutionConfig());
        ExecutionOptions effectiveOptions = mergeExecutionConfig(options, executionConfig);
        String effectiveMode = executionMode;
        if ((effectiveMode == null || effectiveMode.isBlank()) && executionConfig != null) {
            effectiveMode = CaseExecutionConfig.normalizeExecutionMode(executionConfig.getExecutionMode());
        }
        Boolean effectiveHeadless = headless;
        if (effectiveHeadless == null && executionConfig != null && executionConfig.getHeadless() != null) {
            effectiveHeadless = executionConfig.getHeadless();
        }

        log.info("[CaseExecution] Submitting case {} to execute service, customYaml={}, mode={}, headless={}, env={}, loginOverride={}",
                caseId, customYaml != null && !customYaml.isBlank(), effectiveMode, effectiveHeadless,
                effectiveOptions != null ? effectiveOptions.getEnvironmentId() : null,
                effectiveOptions != null ? effectiveOptions.getLoginMethodId() : null);

        // 组装与预览共用同一条代码路径，保证"预览即执行所见"
        java.util.List<ParameterContext> ctxHolder = new java.util.ArrayList<>(1);
        ExecuteRequest request = buildExecuteRequest(testCase, customYaml, effectiveMode, null, effectiveOptions, ctxHolder::add);
        ParameterContext parameterContext = ctxHolder.isEmpty() ? new ParameterContext() : ctxHolder.get(0);
        request.setHeadless(effectiveHeadless != null ? effectiveHeadless : true);
        // Midscene 调优项（深度定位 / 重规划次数）：不传时保持为空，执行机按默认处理
        if (effectiveOptions != null) {
            request.setDeepLocate(effectiveOptions.getDeepLocate());
            request.setReplanningCycleLimit(effectiveOptions.getReplanningCycleLimit());
        }
        if ("YAML".equals(request.getExecutionMode()) && (request.getYamlScript() == null || request.getYamlScript().isBlank())) {
            throw new IllegalArgumentException("yaml脚本未生成");
        }
        if ("NLP".equals(request.getExecutionMode()) && (request.getNlp() == null || request.getNlp().isBlank())) {
            throw new IllegalArgumentException("NLP案例描述未填写");
        }
        if ("CODE".equals(request.getExecutionMode()) && (request.getScript() == null || request.getScript().isBlank())) {
            throw new IllegalArgumentException("录制脚本不存在，请先以 NLP/YAML 模式执行成功以生成录制脚本");
        }
        if ("CODE".equals(request.getExecutionMode()) && !"RECORDED".equalsIgnoreCase(testCase.getScriptStatus())) {
            String statusDesc = testCase.getScriptStatus() == null ? "NONE" : testCase.getScriptStatus();
            String hint = "STALE".equalsIgnoreCase(statusDesc)
                    ? "录制脚本已过期（NLP/YAML 已修改），请先以 NLP/YAML 模式重新执行成功以重新录制"
                    : "请先以 NLP/YAML 模式执行成功以生成录制脚本";
            throw new IllegalArgumentException("录制脚本状态为 " + statusDesc + "，无法以 CODE 模式执行：" + hint);
        }

        // 计划内执行顺序：计划配置了串行/并行则按配置；无配置默认串行（上一个用例执行完才执行下一个）
        if (planId != null || planReportId != null) {
            String concurrency = planConfig != null
                    ? CaseExecutionConfig.normalizeExecutionConcurrency(planConfig.getExecutionConcurrency())
                    : null;
            boolean parallel = CaseExecutionConfig.CONCURRENCY_PARALLEL.equals(concurrency);
            request.setExecutionConcurrency(parallel ? CaseExecutionConfig.CONCURRENCY_PARALLEL : CaseExecutionConfig.CONCURRENCY_SERIAL);
            if (!parallel) {
                String key = batchId != null && !batchId.isBlank() ? batchId : planId;
                if (key != null && !key.isBlank()) request.setSerialGroupKey(key);
            }
        }

        String triggerType = planId != null ? ExecutionDispatcher.TRIGGER_PLAN
                : batchId != null && !batchId.isBlank() ? ExecutionDispatcher.TRIGGER_BATCH : ExecutionDispatcher.TRIGGER_SINGLE;
        String reportEnvId = resolveReportEnvironmentId(testCase, effectiveOptions);
        String executionConfigSnapshot = buildExecutionConfigSnapshot(testCase, planExecutionConfig,
                effectiveOptions, request, reportEnvId, planId != null || planReportId != null);
        return submit(testCase, request, effectiveHeadless, batchId, userId, parameterContext, triggerType, planId, planTotal,
                effectiveOptions, reportId, planReportId, reportTriggerType, reportEnvId, executionConfigSnapshot);
    }

    /**
     * 组装本次执行配置快照（写入预创建的报告，报告概览展示）：
     * 以已保存配置（计划配置优先于用例配置）为底，覆盖本次实际生效的显式参数与解析结果。
     */
    private String buildExecutionConfigSnapshot(TestCase testCase, String planExecutionConfig,
                                                ExecutionOptions effectiveOptions, ExecuteRequest request,
                                                String reportEnvId, boolean planScoped) {
        String savedJson = planExecutionConfig != null && !planExecutionConfig.isBlank()
                ? planExecutionConfig : testCase.getExecutionConfig();
        CaseExecutionConfig snapshot;
        if (savedJson != null && !savedJson.isBlank() && CaseExecutionConfig.parse(savedJson) != null) {
            snapshot = CaseExecutionConfig.effective(savedJson, false);
        } else {
            snapshot = CaseExecutionConfig.defaults(false);
            snapshot.setDispatchMode(null);
        }
        if (request.getExecutionMode() != null) {
            snapshot.setExecutionMode(CaseExecutionConfig.normalizeExecutionMode(request.getExecutionMode()));
        }
        if (request.getHeadless() != null) snapshot.setHeadless(request.getHeadless());
        if (effectiveOptions != null) {
            if (effectiveOptions.getDispatchMode() != null) {
                snapshot.setDispatchMode(CaseExecutionConfig.normalizeDispatchMode(effectiveOptions.getDispatchMode()));
            }
            if (effectiveOptions.getDeepLocate() != null) snapshot.setDeepLocate(effectiveOptions.getDeepLocate());
            if (effectiveOptions.getReplanningCycleLimit() != null) {
                snapshot.setReplanningCycleLimit(effectiveOptions.getReplanningCycleLimit());
            }
            if (effectiveOptions.getParamOverrides() != null && !effectiveOptions.getParamOverrides().isEmpty()) {
                snapshot.setParams(new LinkedHashMap<>(effectiveOptions.getParamOverrides()));
            }
        }
        snapshot.setLoginMethodId(request.getLoginMethod() != null ? request.getLoginMethod().getId() : "");
        // 平台节点固定无头执行，快照记录实际生效值
        if (CaseExecutionConfig.DISPATCH_PLATFORM.equals(snapshot.getDispatchMode())) {
            snapshot.setHeadless(true);
        }
        if (reportEnvId != null) snapshot.setEnvironmentId(reportEnvId);
        if (planScoped && request.getExecutionConcurrency() != null) {
            snapshot.setExecutionConcurrency(request.getExecutionConcurrency());
        }
        if (snapshot.getParams() == null) snapshot.setParams(new LinkedHashMap<>());
        return CaseExecutionConfig.toJson(snapshot);
    }

    /** 报告环境快照：本次显式指定 > 用例绑定环境；不传占位符时也要记录实际执行环境 */
    private String resolveReportEnvironmentId(TestCase testCase, ExecutionOptions options) {
        String requested = options != null ? options.getEnvironmentId() : null;
        try {
            com.smarttesting.platform.entity.Environment env = environmentService.resolveForCase(
                    testCase.getProjectId(), requested, testCase.getEnvironmentId());
            return env != null ? env.getId() : null;
        } catch (RuntimeException e) {
            log.warn("[CaseExecution] 解析报告环境失败（按无环境处理）: caseId={}, err={}", testCase.getId(), e.getMessage());
            return null;
        }
    }

    /**
     * 用例执行配置 + 本次显式执行选项合并：显式传入（含空串登录账户）优先，未传项取用例保存的配置。
     * 无配置且无显式选项时返回 null（与变更前完全一致）。
     */
    static ExecutionOptions mergeExecutionConfig(ExecutionOptions options, CaseExecutionConfig config) {
        String environmentId = options != null ? options.getEnvironmentId() : null;
        Map<String, String> params = options != null && options.getParamOverrides() != null && !options.getParamOverrides().isEmpty()
                ? options.getParamOverrides()
                : (config != null && config.getParams() != null && !config.getParams().isEmpty() ? new LinkedHashMap<>(config.getParams()) : null);
        String loginMethodId = options != null && options.getLoginMethodId() != null
                ? options.getLoginMethodId()
                : (config != null ? config.getLoginMethodId() : null);
        Boolean deepLocate = options != null && options.getDeepLocate() != null
                ? options.getDeepLocate()
                : (config != null ? config.getDeepLocate() : null);
        Integer replanningCycleLimit = options != null && options.getReplanningCycleLimit() != null
                ? options.getReplanningCycleLimit()
                : (config != null ? config.getReplanningCycleLimit() : null);
        String dispatchMode = options != null && options.getDispatchMode() != null && !options.getDispatchMode().isBlank()
                ? options.getDispatchMode()
                : (config != null ? CaseExecutionConfig.normalizeDispatchMode(config.getDispatchMode()) : null);
        boolean nothing = (environmentId == null || environmentId.isBlank())
                && (params == null || params.isEmpty())
                && loginMethodId == null && deepLocate == null && replanningCycleLimit == null
                && (dispatchMode == null || dispatchMode.isBlank());
        return nothing ? null : new ExecutionOptions(environmentId, params, loginMethodId, deepLocate, replanningCycleLimit, dispatchMode);
    }

    /**
     * 统一派发：由 {@link ExecutionDispatcher} 按用户 / 项目的执行方式走本地执行机或平台节点，
     * 并写入执行账本（记录所用环境与最终解析出的参数快照，供排障追溯）。
     */
    private String submit(TestCase testCase, ExecuteRequest request, Boolean headless, String batchId, Long userId,
                          ParameterContext parameterContext, String triggerType, String planId, Integer planTotal,
                          ExecutionOptions effectiveOptions, Long reportId, Long planReportId,
                          String reportTriggerType, String reportEnvId, String executionConfigSnapshot) {
        if (headless != null) request.setHeadless(headless);
        ExecutionDispatcher.DispatchCommand command = ExecutionDispatcher.DispatchCommand
                .of(request, userId, testCase.getProjectId(), testCase.getId(), triggerType)
                .inBatch(batchId, planId, planTotal)
                .record(caseContentHasher.hash(testCase), parameterContext)
                .caseExecution()
                .reportEnvironmentId(reportEnvId)
                .reportTriggerType(reportTriggerType == null ? com.smarttesting.platform.util.ReportConstants.TRIGGER_MANUAL : reportTriggerType);
        if (executionConfigSnapshot != null) command.executionConfig(executionConfigSnapshot);
        if (reportId != null) {
            command.existingReport(reportId, planReportId);
        } else if (planReportId != null) {
            command.planReportId(planReportId);
        }
        if (effectiveOptions != null) command.dispatchMode(effectiveOptions.getDispatchMode());
        return executionDispatcher.dispatch(command);
    }

    /**
     * 预览最终下发执行机的 Midscene 脚本（只读，不下发）。
     * 基于用例已保存内容实时组装，与执行链路共用 buildExecuteRequest；缺失内容以 warnings 返回而非报错。
     */
    public FinalScriptPreview previewFinalScript(String caseId) {
        TestCase testCase = testCaseService.getById(caseId);
        if (testCase == null) {
            throw new IllegalArgumentException("用例不存在: " + caseId);
        }
        List<String> warnings = new ArrayList<>();
        ExecuteRequest request = buildExecuteRequest(testCase, null, null, warnings);

        FinalScriptPreview preview = new FinalScriptPreview();
        preview.setExecutionMode(request.getExecutionMode());
        preview.setYamlScript(request.getYamlScript());
        preview.setNlp(request.getNlp());
        preview.setScript(request.getScript());
        preview.setScriptStatus(testCase.getScriptStatus());
        preview.setTargetUrl(request.getTargetUrl());
        preview.setHeadless(request.getHeadless());
        preview.setTimeout(request.getTimeout());
        preview.setLoginMethod(request.getLoginMethod());
        preview.setWarnings(warnings);
        if (request.getLoginMethod() != null) {
            preview.setLoginYamlPreview(buildLoginYamlPreview(request.getLoginMethod()));
        }
        log.info("[CaseExecution] Final script preview built: caseId={}, mode={}, loginMethod={}",
                caseId, request.getExecutionMode(), request.getLoginMethod() != null);
        return preview;
    }

    /**
     * 组装下发执行机的 ExecuteRequest（执行与预览共用）。
     *
     * @param testCase      用例（已保存内容）
     * @param customYaml    自定义 YAML（可选，优先于 yamlFlow）
     * @param executionMode 指定执行模式（可选，缺省用用例配置）
     * @param warnings      告警收集器（可为 null；非 null 时缺失内容记录告警而非由调用方抛错）
     */
    public ExecuteRequest buildExecuteRequest(TestCase testCase, String customYaml, String executionMode, List<String> warnings) {
        return buildExecuteRequest(testCase, customYaml, executionMode, warnings, null, null);
    }

    /**
     * 组装下发执行机的 ExecuteRequest（执行与预览共用）。
     *
     * @param testCase      用例（已保存内容）
     * @param customYaml    自定义 YAML（可选，优先于 yamlFlow）
     * @param executionMode 指定执行模式（可选，缺省用用例配置）
     * @param warnings      告警收集器（可为 null；非 null 时缺失内容记录告警而非由调用方抛错）
     * @param options       环境 / 参数覆盖（可为 null）
     * @param onResolved    参数解析结果回调（可为 null；执行路径用它取环境与参数快照写执行记录）
     */
    public ExecuteRequest buildExecuteRequest(TestCase testCase, String customYaml, String executionMode, List<String> warnings,
                                              ExecutionOptions options, java.util.function.Consumer<ParameterContext> onResolved) {
        String caseId = testCase.getId();
        String name = testCase.getName();

        String selectedMode = executionMode == null || executionMode.isBlank() ? testCase.getExecutionMode() : executionMode;
        String mode;
        if ("CODE".equalsIgnoreCase(selectedMode)) {
            mode = "CODE";
        } else if ("YAML".equalsIgnoreCase(selectedMode)) {
            mode = "YAML";
        } else {
            mode = "NLP";
        }
        String yamlScript = customYaml != null && !customYaml.isBlank() ? customYaml : testCase.getYamlFlow();
        if (warnings != null) {
            if ("YAML".equals(mode) && (yamlScript == null || yamlScript.isBlank())) {
                warnings.add("YAML 模式：yamlFlow 未生成，执行时将被拒绝（yaml脚本未生成）");
            }
            if ("NLP".equals(mode) && (testCase.getNlp() == null || testCase.getNlp().isBlank())) {
                warnings.add("NLP 模式：案例描述未填写，执行时将被拒绝（NLP案例描述未填写）");
            }
            if ("CODE".equals(mode)) {
                if (testCase.getScript() == null || testCase.getScript().isBlank()) {
                    warnings.add("CODE 模式：尚无录制脚本，执行时将被拒绝（需先以 NLP/YAML 模式执行成功生成录制脚本）");
                } else if ("STALE".equalsIgnoreCase(testCase.getScriptStatus())) {
                    warnings.add("CODE 模式：录制脚本已过期（NLP/YAML 已修改），执行时将被拒绝（需重新录制）");
                }
            }
        }

        ExecuteRequest request = new ExecuteRequest();
        request.setId(caseId);
        request.setName(name);
        request.setNlp(testCase.getNlp());
        request.setYamlScript(yamlScript);
        // CODE 模式：直接下发录制脚本（仅 RECORDED 状态可用；校验在 execute() 入口前置）
        if ("CODE".equals(mode)) {
            request.setScript(testCase.getScript());
            // 步骤截图模式取全局 AI 配置（ERROR=仅失败/兜底步骤，默认；ALL=全步骤截图）
            AiConfig aiConfig = aiConfigService.getCurrentConfig();
            request.setScreenshotMode(aiConfig != null && "ALL".equalsIgnoreCase(aiConfig.getCodeScreenshotMode()) ? "ALL" : "ERROR");
        }
        // 执行模型：平台配置了才下发，未配置时执行端沿用自身配置
        request.setExecutionModel(aiConfigService.resolveExecutionModel());

        // 登录方式：非免登录且未被禁用时注入登录负载（执行已有用例同样需要登录阶段，否则 NLP 模式浏览器停在空白页）
        // 账户解析：本次执行临时指定 > 用例直绑 > 所属环境默认账户 > 无
        LoginMethod loginMethod = null;
        List<String> loginCaseRefs = new ArrayList<>();
        String overrideLoginId = options == null ? null : options.getLoginMethodId();
        String loginMethodId = overrideLoginId != null ? overrideLoginId
                : environmentService.resolveCaseLoginMethodId(testCase.getLoginMethodId(), testCase.getEnvironmentId());
        if (overrideLoginId != null && !overrideLoginId.isBlank()) {
            // 临时指定的账户必须真实存在且属于同一项目，不能借执行接口用到别的项目的账号
            LoginMethod override = loginMethodService.getById(overrideLoginId);
            if (override == null) {
                throw new IllegalArgumentException("登录账户不存在: " + overrideLoginId);
            }
            if (override.getProjectId() != null && testCase.getProjectId() != null
                    && !override.getProjectId().equals(testCase.getProjectId())) {
                throw new IllegalArgumentException("登录账户不属于当前项目: " + overrideLoginId);
            }
        }
        if (loginMethodId != null && !loginMethodId.isBlank()) {
            loginMethod = loginMethodService.getById(loginMethodId);
            if (loginMethod != null && !isLoginEnabled(loginMethod)) {
                // 禁用统一登录：不注入登录负载，登录由用例自身的描述/脚本完成（NLP 登录前缀也不剥离）
                log.info("[CaseExecution] Login method disabled, skip unified login: id={}", loginMethod.getId());
            } else if (loginMethod != null && !"none".equals(loginMethod.getType())) {
                ExecuteRequest.LoginMethodPayload payload = new ExecuteRequest.LoginMethodPayload();
                payload.setId(loginMethod.getId());
                payload.setType(loginMethod.getType());
                payload.setLoginUrl(loginMethod.getLoginUrl());
                payload.setUsername(loginMethod.getUsername());
                payload.setPassword(loginMethod.getPassword());
                payload.setStepsNlp(loginMethod.getStepsNlp());
                payload.setYamlScript(loginMethod.getYamlScript());
                // 平台保存的登录缓存随请求下发（纳管节点上的容器没有本地缓存文件）；平台没有时不带
                payload.setCacheContent(loginMethod.getCacheContent());
                // 登录方式是项目级共享资产（登录缓存也按"登录方式 + 环境"共用），不能引用某个用例的变量：
                // 把 ${case.…} 改成转义形式，引擎按字面量输出（等同于未解析）；引用清单随请求带出，供告警使用
                neutralizeCaseRefs(payload);
                loginCaseRefs.addAll(caseRefsInLogin(payload));
                if (!loginCaseRefs.isEmpty()) {
                    log.warn("[CaseExecution] 登录方式引用了用例变量，执行时将原样输出: loginMethodId={}, names={}",
                            loginMethod.getId(), loginCaseRefs);
                }
                request.setLoginMethod(payload);
                log.info("[CaseExecution] Login method injected: id={}, type={}", loginMethod.getId(), loginMethod.getType());
                // 存量用例兼容：nlp 中若残留旧的登录前缀（"打开 xxx，输入登录名 xxx，密码 xxx…"），剥离后再下发
                // （登录由登录方式阶段独立执行，业务 NLP 重复登录会导致页面上下文错乱）
                if (request.getNlp() != null) {
                    request.setNlp(stripLegacyLoginPrefix(request.getNlp(), loginMethod));
                }
            }
        }
        // NLP 模式：步骤补充上下文随 nlp 生效（nlp 若被登录前缀剥离等改写，按行匹配迁移索引）；YAML/CODE 模式不消费
        if ("NLP".equals(mode)) {
            String finalNlp = request.getNlp();
            String contextsJson = testCase.getNlp() != null && testCase.getNlp().equals(finalNlp)
                    ? testCase.getStepContexts()
                    : com.smarttesting.platform.util.StepContexts.migrateJson(
                            testCase.getStepContexts(), testCase.getNlp(), finalNlp);
            java.util.Map<Integer, String> normalizedContexts =
                    com.smarttesting.platform.util.StepContexts.parseLenient(contextsJson);
            if (!normalizedContexts.isEmpty()) {
                java.util.Map<String, String> contextMap = new java.util.LinkedHashMap<>();
                for (java.util.Map.Entry<Integer, String> entry : normalizedContexts.entrySet()) {
                    contextMap.put(String.valueOf(entry.getKey()), entry.getValue());
                }
                request.setStepContexts(contextMap);
            }
        }
        // 统一步骤列表：NLP 模式且有 steps 时，先把 group/ref 编译期递归内联展开为平铺步骤（环检测+深度≤5+实参绑定），
        // 再下发结构化步骤（引擎按 opType 分发，默认 aiAct）；无 steps 退回按行 aiAct（存量兼容）
        if ("NLP".equals(mode) && com.smarttesting.platform.util.Steps.hasSteps(testCase.getSteps())) {
            String expandedSteps = stepExpander.expandToJson(testCase.getSteps());
            request.setSteps(com.smarttesting.platform.util.Steps.toPayloads(expandedSteps));
        }
        request.setExecutionMode(mode);
        request.setTimeout(600 * 1000);
        request.setHeadless(true);
        request.setCacheContent(testCase.getCacheContent());
        projectExecutionSettingsService.apply(testCase.getProjectId(), request);

        // 目标网址：用例测试地址优先；为空且本次不登录时回退执行环境地址（${baseUrl} 占位符，由引擎按环境渲染）；
        // 环境地址也为空则回退 YAML 中的 web.url（三种模式一致；YAML 模式由引擎优先使用 targetUrl）。
        // 有登录账户且用例地址为空时维持不下发：登录后由登录方式阶段决定去向，避免额外导航跳过登录后重定向页。
        String requestedEnvironmentId = options != null ? options.getEnvironmentId() : null;
        Environment resolvedEnv = null;
        if (isBlank(testCase.getUrl()) && request.getLoginMethod() == null
                && (!isBlank(requestedEnvironmentId) || !isBlank(testCase.getEnvironmentId()))) {
            resolvedEnv = environmentService.resolveForCase(
                    testCase.getProjectId(), requestedEnvironmentId, testCase.getEnvironmentId());
        }
        String envBaseUrl = resolvedEnv == null ? null : EnvironmentService.variablesOf(resolvedEnv).get("baseUrl");
        String targetUrl = resolveTargetUrl(testCase.getUrl(), envBaseUrl, yamlScript);
        if (targetUrl != null) {
            request.setTargetUrl(targetUrl);
        } else if (warnings != null) {
            warnings.add(mode + " 模式：未设置测试地址且 YAML 中无 web.url，执行时将不做前置导航（targetUrl 为空）");
        }
        if (isBlank(testCase.getUrl()) && request.getLoginMethod() == null
                && (envBaseUrl == null || envBaseUrl.isBlank()) && targetUrl != null) {
            String warn = "用例未设置测试地址且执行环境未配置 baseUrl，入口地址回退为 YAML 中的 web.url：" + targetUrl;
            if (warnings != null) warnings.add(warn);
            log.warn("[CaseExecution] caseId={}, {}", caseId, warn);
        }

        // 域名解析快照：执行环境的映射随请求带入平台节点作业容器（agent 注入 /etc/hosts）；本地执行机忽略
        Environment hostEnv = resolvedEnv;
        if (hostEnv == null && (!isBlank(requestedEnvironmentId) || !isBlank(testCase.getEnvironmentId()))) {
            try {
                hostEnv = environmentService.resolveForCase(
                        testCase.getProjectId(), requestedEnvironmentId, testCase.getEnvironmentId());
            } catch (RuntimeException e) {
                log.warn("[CaseExecution] 解析执行环境失败（不携带域名解析）: caseId={}, err={}", caseId, e.getMessage());
            }
        }
        if (hostEnv != null) {
            Map<String, String> hostMapping = EnvironmentService.hostMappingOf(hostEnv);
            if (!hostMapping.isEmpty()) request.setHostMapping(hostMapping);
        }

        // YAML 模式且注入了登录方式：剔除 YAML 中的登录 task（登录由登录方式阶段独立缓存执行，避免重复登录）
        if ("YAML".equals(mode) && request.getLoginMethod() != null) {
            yamlScript = stripLoginTask(yamlScript);
            request.setYamlScript(yamlScript);
        }

        // 参数与环境：仅含占位符时介入（在登录前缀剥离 / 登录 task 剔除之后，扫描的是最终下发文本）
        ParameterContext parameterContext = applyParameters(testCase, request, options, warnings, resolvedEnv, loginCaseRefs);
        if (onResolved != null) onResolved.accept(parameterContext);

        return request;
    }

    /**
     * 登录阶段 YAML 预览（仅用于前端展示）。
     * ⚠️ 模板与 execute-service/src/core/yaml-runner.ts buildLoginYaml 保持同步，修改任一侧需同步另一侧：
     * 优先使用预生成的 yamlScript；否则按 账号/密码/补充步骤 模板拼接，
     * 补充步骤中以 [动态] 开头的行 → 该步骤标记 cacheable: false（验证码等动态内容不缓存）。
     */
    private String buildLoginYamlPreview(ExecuteRequest.LoginMethodPayload lm) {
        if (lm.getYamlScript() != null && !lm.getYamlScript().trim().isEmpty()) {
            try {
                org.yaml.snakeyaml.Yaml yaml = new org.yaml.snakeyaml.Yaml();
                Object loaded = yaml.load(lm.getYamlScript());
                if (loaded instanceof Map) {
                    Object tasks = ((Map<?, ?>) loaded).get("tasks");
                    if (tasks != null) {
                        Map<String, Object> doc = new LinkedHashMap<>();
                        doc.put("tasks", tasks);
                        return yaml.dump(doc);
                    }
                }
            } catch (Exception e) {
                log.warn("[CaseExecution] buildLoginYamlPreview 解析登录 yamlScript 失败，按原样展示: {}", e.getMessage());
            }
            return lm.getYamlScript();
        }

        String username = lm.getUsername() == null ? "" : lm.getUsername();
        String password = lm.getPassword() == null ? "" : lm.getPassword();
        StringBuilder sb = new StringBuilder();
        sb.append("tasks:\n").append("  - name: 登录\n").append("    flow:\n");
        sb.append("      - aiInput: '").append(username.replace("'", "''")).append("'\n");
        sb.append("        locate: 账号或用户名输入框\n");
        sb.append("      - aiInput: '").append(password.replace("'", "''")).append("'\n");
        sb.append("        locate: 密码输入框\n");
        if (lm.getStepsNlp() != null) {
            for (String raw : lm.getStepsNlp().split("\n")) {
                String s = raw.trim();
                if (s.isEmpty()) continue;
                boolean dynamic = s.startsWith("[动态]");
                String text = dynamic ? s.substring(4).trim() : s;
                sb.append("      - aiAct: '").append(text.replace("'", "''")).append("'\n");
                if (dynamic) sb.append("        cacheable: false\n");
            }
        }
        sb.append("      - aiAct: '点击登录按钮，完成登录'\n");
        // 等待登录跳转完成，避免业务步骤在页面加载中执行（查询类步骤永不缓存，不影响登录缓存复用）
        sb.append("      - aiWaitFor: '登录已完成，页面已进入登录后的主界面'");
        return sb.toString();
    }

    /** 执行选项：环境 ID、参数覆盖值、本次执行临时使用的登录账户、Midscene 调优项；全空时与现状完全一致 */
    public static class ExecutionOptions {
        private final String environmentId;
        private final Map<String, String> paramOverrides;
        /** 本次执行临时使用的登录账户 id；null = 不覆盖（按用例绑定 / 环境默认解析），空串 = 本次不登录 */
        private final String loginMethodId;
        /** Midscene 深度定位；null = 不传（执行机按默认关闭） */
        private final Boolean deepLocate;
        /** Midscene 每步重规划次数上限；null = 不传（按 Midscene 默认） */
        private final Integer replanningCycleLimit;
        /** 用例执行方式（LOCAL / PLATFORM）；null = 按用户个人执行机地址默认规则 */
        private final String dispatchMode;

        public ExecutionOptions(String environmentId, Map<String, String> paramOverrides) {
            this(environmentId, paramOverrides, null, null, null, null);
        }

        public ExecutionOptions(String environmentId, Map<String, String> paramOverrides, String loginMethodId) {
            this(environmentId, paramOverrides, loginMethodId, null, null, null);
        }

        public ExecutionOptions(String environmentId, Map<String, String> paramOverrides, String loginMethodId,
                                Boolean deepLocate, Integer replanningCycleLimit) {
            this(environmentId, paramOverrides, loginMethodId, deepLocate, replanningCycleLimit, null);
        }

        public ExecutionOptions(String environmentId, Map<String, String> paramOverrides, String loginMethodId,
                                Boolean deepLocate, Integer replanningCycleLimit, String dispatchMode) {
            this.environmentId = environmentId;
            this.paramOverrides = paramOverrides;
            this.loginMethodId = loginMethodId;
            this.deepLocate = deepLocate;
            this.replanningCycleLimit = replanningCycleLimit;
            this.dispatchMode = dispatchMode;
        }

        public static ExecutionOptions of(String environmentId, Map<String, String> paramOverrides) {
            return of(environmentId, paramOverrides, null, null, null, null);
        }

        public static ExecutionOptions of(String environmentId, Map<String, String> paramOverrides, String loginMethodId) {
            return of(environmentId, paramOverrides, loginMethodId, null, null, null);
        }

        public static ExecutionOptions of(String environmentId, Map<String, String> paramOverrides, String loginMethodId,
                                          Boolean deepLocate, Integer replanningCycleLimit) {
            return of(environmentId, paramOverrides, loginMethodId, deepLocate, replanningCycleLimit, null);
        }

        public static ExecutionOptions of(String environmentId, Map<String, String> paramOverrides, String loginMethodId,
                                          Boolean deepLocate, Integer replanningCycleLimit, String dispatchMode) {
            boolean noEnv = environmentId == null || environmentId.isBlank();
            boolean noParams = paramOverrides == null || paramOverrides.isEmpty();
            boolean noDispatch = dispatchMode == null || dispatchMode.isBlank();
            return noEnv && noParams && loginMethodId == null && deepLocate == null && replanningCycleLimit == null && noDispatch ? null
                    : new ExecutionOptions(environmentId, paramOverrides, loginMethodId, deepLocate, replanningCycleLimit, dispatchMode);
        }

        public String getEnvironmentId() { return environmentId; }
        public Map<String, String> getParamOverrides() { return paramOverrides; }
        /** null = 不覆盖；空串 = 本次不登录；其余 = 临时使用的账户 id */
        public String getLoginMethodId() { return loginMethodId; }
        public Boolean getDeepLocate() { return deepLocate; }
        public Integer getReplanningCycleLimit() { return replanningCycleLimit; }
        public String getDispatchMode() { return dispatchMode; }
    }

    /** 本次执行的参数解析上下文：所用环境、最终参数值、未解析项、缓存分片标识 */
    public static class ParameterContext {
        private String environmentId;
        private String cacheKey;
        private Map<String, String> values = new LinkedHashMap<>();
        private List<String> unresolved = new ArrayList<>();
        private static final com.fasterxml.jackson.databind.ObjectMapper MAPPER = new com.fasterxml.jackson.databind.ObjectMapper();

        public String getEnvironmentId() { return environmentId; }
        public String getCacheKey() { return cacheKey; }
        public Map<String, String> getValues() { return values; }
        public List<String> getUnresolved() { return unresolved; }

        String toSnapshotJson() {
            if (values == null || values.isEmpty()) return null;
            try {
                return MAPPER.writeValueAsString(values);
            } catch (Exception e) {
                return null;
            }
        }
    }

    /**
     * 参数与环境接入（design D3/D4）：仅当请求中存在有效占位符时才介入，否则原样返回，存量用例零改动。
     * - 环境：请求指定（须属于用例项目，否则 IllegalArgumentException）→ 项目当前环境 → 无环境
     * - 参数：按 执行传入 > 环境变量 解析出扁平路径表下发；平台不渲染，由执行引擎在入口渲染
     * - 缓存：含占位符时下发 cacheKey（env_{环境ID} / base），缓存内容改读分片缓存
     */
    public ParameterContext applyParameters(TestCase testCase, ExecuteRequest request, ExecutionOptions options, List<String> warnings) {
        return applyParameters(testCase, request, options, warnings, null);
    }

    /** @param resolvedEnv 入口地址解析阶段已解析出的执行环境（可为 null；null 时在此按需解析） */
    private ParameterContext applyParameters(TestCase testCase, ExecuteRequest request, ExecutionOptions options, List<String> warnings,
                                             Environment resolvedEnv) {
        return applyParameters(testCase, request, options, warnings, resolvedEnv, new ArrayList<>());
    }

    /** @param loginCaseRefs 组装阶段从登录方式字段里转义的用例变量引用（已不可解析，计入未解析） */
    private ParameterContext applyParameters(TestCase testCase, ExecuteRequest request, ExecutionOptions options, List<String> warnings,
                                             Environment resolvedEnv, List<String> loginCaseRefs) {
        ParameterContext ctx = new ParameterContext();
        if (!hasPlaceholder(request)) return ctx;

        // 环境：请求指定 > 用例字段（仅对该用例生效）> 无环境
        String requestedEnvironmentId = options != null ? options.getEnvironmentId() : null;
        Environment env = resolvedEnv != null ? resolvedEnv : environmentService.resolveForCase(
                testCase.getProjectId(), requestedEnvironmentId, testCase.getEnvironmentId());
        Map<String, String> overrides = options != null ? options.getParamOverrides() : null;
        // 用例变量取用例已保存的内容（test_cases.case_variables）
        ParameterService.Resolution resolution = parameterService.resolveForEnvironment(
                env, overrides, testCase.getCaseVariables(), parameterTexts(request));

        ctx.environmentId = env != null ? env.getId() : null;
        ctx.cacheKey = env != null ? "env_" + env.getId() : "base";
        ctx.values = resolution.getValues();
        ctx.unresolved = new ArrayList<>(resolution.getUnresolved());
        ctx.unresolved.addAll(loginCaseRefs);

        request.setParams(resolution.getValues().isEmpty() ? null : resolution.getValues());
        request.setCacheKey(ctx.cacheKey);
        // 分片缓存不存在时不回落到单列缓存（避免串环境）
        request.setCacheContent(testCaseService.getShardedCache(testCase.getId(), ctx.cacheKey));
        if (warnings != null && !resolution.getUnresolved().isEmpty()) {
            warnings.add("未解析占位符：" + String.join(", ", resolution.getUnresolved()) + "（执行时将原样输出）");
        }
        if (warnings != null && !loginCaseRefs.isEmpty()) {
            warnings.add("登录方式引用了用例变量：" + String.join(", ", loginCaseRefs)
                    + "（登录方式只能引用环境变量，执行时将原样输出）");
        }
        if (!ctx.unresolved.isEmpty()) {
            log.warn("[CaseExecution] Unresolved placeholders: caseId={}, names={}", testCase.getId(), ctx.unresolved);
        }
        return ctx;
    }

    /** 未转义的 `${case.…}`：登录方式字段里出现即为用例变量引用 */
    private static final java.util.regex.Pattern LOGIN_CASE_REF =
            java.util.regex.Pattern.compile("(?<!\\$)\\$\\{(case\\.[^}\\n]{1,200})\\}");
    /** 转义后的 `$${case.…}` */
    private static final java.util.regex.Pattern ESCAPED_CASE_REF =
            java.util.regex.Pattern.compile("\\$\\$\\{(case\\.[^}\\n]{1,200})\\}");

    /** 登录方式五个字段里被转义的用例变量引用（如 case.订单.编号），在 {@link #neutralizeCaseRefs} 之后调用 */
    static List<String> caseRefsInLogin(ExecuteRequest.LoginMethodPayload lm) {
        List<String> out = new ArrayList<>();
        for (String text : new String[]{lm.getLoginUrl(), lm.getUsername(), lm.getPassword(),
                lm.getStepsNlp(), lm.getYamlScript()}) {
            if (text == null || text.isEmpty()) continue;
            java.util.regex.Matcher m = ESCAPED_CASE_REF.matcher(text);
            while (m.find() && !out.contains(m.group(1))) out.add(m.group(1));
        }
        return out;
    }

    /** 把登录方式字段里的 `${case.…}` 改成 `$${case.…}`（转义：引擎输出字面量，不解析） */
    private static void neutralizeCaseRefs(ExecuteRequest.LoginMethodPayload lm) {
        lm.setLoginUrl(escapeCaseRefs(lm.getLoginUrl()));
        lm.setUsername(escapeCaseRefs(lm.getUsername()));
        lm.setPassword(escapeCaseRefs(lm.getPassword()));
        lm.setStepsNlp(escapeCaseRefs(lm.getStepsNlp()));
        lm.setYamlScript(escapeCaseRefs(lm.getYamlScript()));
    }

    private static String escapeCaseRefs(String text) {
        return text == null || text.isEmpty() ? text : LOGIN_CASE_REF.matcher(text).replaceAll("\\$\\$\\{$1\\}");
    }

    /** 用例四字段（已含自定义 YAML、登录前缀剥离后的 nlp）或启用的登录方式五字段任一含有效占位符 */
    static boolean hasPlaceholder(ExecuteRequest request) {
        if (PlaceholderScanner.containsAnyPlaceholder(
                request.getNlp(), request.getYamlScript(),
                PlaceholderScanner.stripLineComments(request.getScript()), request.getTargetUrl())) {
            return true;
        }
        if (request.getStepContexts() != null) {
            for (String text : request.getStepContexts().values()) {
                if (PlaceholderScanner.containsAnyPlaceholder(text)) return true;
            }
        }
        for (String text : stepTexts(request)) {
            if (PlaceholderScanner.containsAnyPlaceholder(text)) return true;
        }
        ExecuteRequest.LoginMethodPayload lm = request.getLoginMethod();
        return lm != null && PlaceholderScanner.containsAnyPlaceholder(
                lm.getLoginUrl(), lm.getUsername(), lm.getPassword(), lm.getStepsNlp(), lm.getYamlScript());
    }

    /** 参与占位符扫描的文本（与执行引擎渲染的字段一致） */
    static List<String> parameterTexts(ExecuteRequest request) {
        List<String> texts = new ArrayList<>();
        addText(texts, request.getNlp());
        addText(texts, request.getYamlScript());
        // 录制脚本只扫描代码：整行注释里的示例占位符（如头部说明里的 ${name}）不是用例引用的参数
        addText(texts, PlaceholderScanner.stripLineComments(request.getScript()));
        addText(texts, request.getTargetUrl());
        if (request.getStepContexts() != null) {
            for (String text : request.getStepContexts().values()) addText(texts, text);
        }
        ExecuteRequest.LoginMethodPayload lm = request.getLoginMethod();
        if (lm != null) {
            addText(texts, lm.getLoginUrl());
            addText(texts, lm.getUsername());
            addText(texts, lm.getPassword());
            addText(texts, lm.getStepsNlp());
            addText(texts, lm.getYamlScript());
        }
        texts.addAll(stepTexts(request));
        return texts;
    }

    /** 统一步骤列表中参与占位符扫描的文本：每步 intent + params 内的字符串值（递归） */
    static List<String> stepTexts(ExecuteRequest request) {
        List<String> texts = new ArrayList<>();
        if (request.getSteps() == null) return texts;
        for (com.smarttesting.platform.model.StepPayload s : request.getSteps()) {
            addText(texts, s.getIntent());
            collectParamTexts(s.getParams(), texts);
        }
        return texts;
    }

    private static void collectParamTexts(Object node, List<String> texts) {
        if (node instanceof String) {
            addText(texts, (String) node);
        } else if (node instanceof Map) {
            for (Object v : ((Map<?, ?>) node).values()) collectParamTexts(v, texts);
        } else if (node instanceof List) {
            for (Object v : (List<?>) node) collectParamTexts(v, texts);
        }
    }

    private static void addText(List<String> texts, String s) {
        if (s != null && !s.isEmpty()) texts.add(s);
    }

    /**
     * 剥离存量用例 nlp 中残留的登录前缀（旧版会把登录方式策略生成的 NLP 拼在业务步骤前）。
     * 匹配首段：打开 <url>，输入登录名 <账号>，密码 <密码>…（含补充步骤），剥离后返回纯业务步骤。
     */
    private String stripLegacyLoginPrefix(String nlp, LoginMethod lm) {
        if (nlp == null || nlp.isBlank() || lm.getUsername() == null) return nlp;
        String[] lines = nlp.split("\n", 2);
        String firstLine = lines[0].trim();
        boolean isLegacyLoginPrefix =
                firstLine.startsWith("打开") &&
                firstLine.contains("输入登录名") &&
                firstLine.contains(lm.getUsername());
        if (isLegacyLoginPrefix) {
            String rest = lines.length > 1 ? lines[1].trim() : "";
            log.info("[CaseExecution] 已剥离 nlp 中残留的登录前缀（登录由登录方式阶段执行）");
            return rest;
        }
        return nlp;
    }

    /**
     * 登录方式是否启用统一登录：null 视为启用（兼容未设置该字段的存量数据）
     */
    static boolean isLoginEnabled(LoginMethod loginMethod) {
        return loginMethod != null && (loginMethod.getEnabled() == null || loginMethod.getEnabled() != 0);
    }

    /**
     * 目标地址解析：用例测试地址优先；为空且环境有 baseUrl → {@code ${baseUrl}} 占位符（引擎按环境渲染，
     * 占位符形式保证 CODE 录制脚本可还原）；否则回退 YAML 中的 web.url；均为空时返回 null。
     * 纯函数，三种执行模式共用，可单测。
     */
    static String resolveTargetUrl(String caseUrl, String envBaseUrl, String yamlScript) {
        if (caseUrl != null && !caseUrl.isBlank()) {
            return caseUrl.trim();
        }
        if (envBaseUrl != null && !envBaseUrl.isBlank()) {
            return "${baseUrl}";
        }
        return extractWebUrl(yamlScript);
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    /**
     * 从 YAML 文本中提取 web.url（用例未设置测试地址时的兜底导航地址）
     */
    static String extractWebUrl(String yamlScript) {
        if (yamlScript == null || yamlScript.isBlank()) return null;
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("(?m)^\\s*url:\\s*(https?://\\S+)\\s*$")
                .matcher(yamlScript);
        return m.find() ? m.group(1) : null;
    }

    /**
     * 剔除 YAML 中 name 以「登录」开头的 task（登录由登录方式阶段独立执行）
     */
    @SuppressWarnings("unchecked")
    private String stripLoginTask(String yamlScript) {
        if (yamlScript == null || yamlScript.isBlank()) return yamlScript;
        try {
            org.yaml.snakeyaml.Yaml yaml = new org.yaml.snakeyaml.Yaml();
            Object loaded = yaml.load(yamlScript);
            if (!(loaded instanceof java.util.Map)) return yamlScript;
            java.util.Map<String, Object> doc = (java.util.Map<String, Object>) loaded;
            Object tasks = doc.get("tasks");
            if (!(tasks instanceof java.util.List) || ((java.util.List<?>) tasks).size() <= 1) return yamlScript;
            java.util.List<Object> rest = new java.util.ArrayList<>();
            boolean removed = false;
            for (Object t : (java.util.List<?>) tasks) {
                if (t instanceof java.util.Map) {
                    Object name = ((java.util.Map<?, ?>) t).get("name");
                    if (name != null && String.valueOf(name).startsWith("登录")) {
                        removed = true;
                        continue;
                    }
                }
                rest.add(t);
            }
            if (removed && !rest.isEmpty()) {
                doc.put("tasks", rest);
                log.info("[CaseExecution] 已剔除 YAML 中的登录 task（由登录方式阶段执行）");
                return yaml.dump(doc);
            }
        } catch (Exception e) {
            log.warn("[CaseExecution] stripLoginTask 解析失败，按原样执行: {}", e.getMessage());
        }
        return yamlScript;
    }

}
