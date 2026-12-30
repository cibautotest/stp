package com.smarttesting.platform.service;

import com.smarttesting.platform.entity.Environment;
import com.smarttesting.platform.entity.LoginMethod;
import com.smarttesting.platform.entity.TestCase;
import com.smarttesting.platform.util.CaseContentDigest;
import com.smarttesting.platform.model.CreateAndExecuteRequest;
import com.smarttesting.platform.model.CreateAndExecuteResponse;
import com.smarttesting.platform.model.ExecuteRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 创建测试用例并异步执行编排服务
 * 流程：创建 TestCase 记录 → 调用 execute-service 异步执行 → 返回 caseId + executionId
 */
@Service
public class CreateAndExecuteService {

    private static final Logger log = LoggerFactory.getLogger(CreateAndExecuteService.class);

    @Resource
    private TestCaseService testCaseService;

    @Resource
    private AiConfigService aiConfigService;

    @Resource
    private ExecutionDispatcher executionDispatcher;

    @Resource
    private ProjectExecutionSettingsService projectExecutionSettingsService;

    @Resource
    private LoginMethodService loginMethodService;

    @Resource
    private NlpStandardizationService nlpStandardizationService;

    @Resource
    private CaseExecutionService caseExecutionService;

    @Resource
    private EnvironmentService environmentService;

    @Resource
    private ExecutionReportService executionReportService;

    @Resource
    private CaseContentHasher caseContentHasher;

    @Resource
    private StepExpander stepExpander;

    /**
     * 创建用例并触发异步执行
     *
     * @param request 创建请求（projectId, name, nlp, customYaml）
     * @return caseId 和 executionId
     */
    public CreateAndExecuteResponse createAndExecute(CreateAndExecuteRequest request, Long userId) {
        // 统一步骤列表优先：有 steps 时派生 nlp、固定 NLP、跳过文本标准化（steps 为唯一真相源）
        boolean hasSteps = com.smarttesting.platform.util.Steps.hasSteps(request.getSteps());
        if (hasSteps) {
            String derivedNlp = com.smarttesting.platform.util.Steps.deriveNlp(request.getSteps());
            if (derivedNlp != null) request.setNlp(derivedNlp);
        } else {
            // Step 0: NLP 标准化（插件/用户输入的口语化步骤 → 每行一个标准步骤；动态内容打 [动态] 标签）。
            // AI 不可用时降级为本地关键词标记，不阻塞创建流程。
            String rawNlp = request.getNlp();
            String standardizedNlp = nlpStandardizationService.standardize(rawNlp);
            if (standardizedNlp != null && !standardizedNlp.isBlank()) {
                request.setNlp(standardizedNlp);
                log.info("[CreateAndExecute] NLP 已标准化（{} 字符 → {} 字符）",
                        rawNlp == null ? 0 : rawNlp.length(), standardizedNlp.length());
            }
        }

        // Step 1: 构建 TestCase 并保存（保存标准化后的 NLP，用例详情/报告呈现标准步骤）
        // 插件录制时收集的页面数据先写进执行环境，后面步骤里的 ${分组.字段} 占位符才能解析到取值
        List<String> pageDataConflicts = importPageData(request);
        TestCase testCase = new TestCase();
        testCase.setProjectId(request.getProjectId());
        testCase.setDirectoryId(request.getDirectoryId());
        testCase.setLoginMethodId(request.getLoginMethodId());
        testCase.setName(request.getName() != null ? request.getName() : extractName(request.getNlp()));
        testCase.setDescription(request.getDescription());
        testCase.setNlp(request.getNlp());
        if (hasSteps) {
            testCase.setSteps(request.getSteps());
            testCase.setExecutionMode("NLP");
        }
        testCase.setYamlFlow(request.getCustomYaml() != null ? request.getCustomYaml() : "");
        // 用例级执行环境：随用例保存，之后该用例默认使用它
        testCase.setEnvironmentId(request.getEnvironmentId());
        // 测试地址：插件/前端传入的目标网址落库，后续执行以用例地址为准（插件录制时取当前标签页地址）
        if (request.getTargetUrl() != null && !request.getTargetUrl().isBlank()) {
            testCase.setUrl(request.getTargetUrl().trim());
        }
        testCase.setStatus("PENDING");
        testCase.setCreatedBy(userId);
        testCase.setUpdatedBy(userId);
        testCase.setCreatedAt(LocalDateTime.now());
        testCase.setUpdatedAt(LocalDateTime.now());
        // 变量引用索引：nlp / yamlFlow / script / url 中的 
        testCaseService.refreshVariableRefs(testCase);
        testCaseService.save(testCase);

        String caseId = testCase.getId();
        log.info("[CreateAndExecute] TestCase created: id={}, name={}, projectId={}", caseId, testCase.getName(), request.getProjectId());

        // Step 2: 调用 execute-service 异步执行
        ExecuteRequest executeRequest = new ExecuteRequest();
        executeRequest.setId(caseId);
        executeRequest.setName(testCase.getName());
        executeRequest.setTimeout(600000);
        executeRequest.setHeadless(request.getHeadless() != null ? request.getHeadless() : true);
        // Midscene 调优（插件导出弹窗可选）：不传时保持为空，执行机按默认处理
        executeRequest.setDeepLocate(request.getDeepLocate());
        executeRequest.setReplanningCycleLimit(request.getReplanningCycleLimit());
        // 执行模型：平台配置了才下发，未配置时执行端沿用自身配置
        executeRequest.setExecutionModel(aiConfigService.resolveExecutionModel());
        // yamlScript: 优先使用 customYaml（已转好的 YAML），fallback 到 NLP 原始文本
        executeRequest.setNlp(request.getNlp());
        String mode = "YAML".equalsIgnoreCase(request.getExecutionMode()) ? "YAML" : "NLP";
        String yamlScript = request.getCustomYaml();
        if ("YAML".equals(mode) && (yamlScript == null || yamlScript.isBlank())) {
            throw new IllegalArgumentException("yaml脚本未生成");
        }
        executeRequest.setYamlScript(yamlScript);
        executeRequest.setExecutionMode(mode);
        // 统一步骤列表：NLP 模式且有 steps 时展开 group/ref 后下发平铺步骤（引擎按 opType 分发）
        if ("NLP".equals(mode) && hasSteps) {
            String expandedSteps = stepExpander.expandToJson(testCase.getSteps());
            executeRequest.setSteps(com.smarttesting.platform.util.Steps.toPayloads(expandedSteps));
        }
        // 插件同步：目标网址走独立字段（不拼进 NLP；执行引擎登录后先导航到该地址再执行业务步骤）
        if (request.getTargetUrl() != null && !request.getTargetUrl().isBlank()) {
            executeRequest.setTargetUrl(request.getTargetUrl().trim());
        }
        projectExecutionSettingsService.apply(request.getProjectId(), executeRequest);

        // 登录方式：非免登录时注入登录负载；请求未指定账户时回退到请求指定环境的默认账户（存量用例无账户时按免登录兼容）
        String loginMethodId = request.getLoginMethodId();
        if (loginMethodId == null || loginMethodId.isBlank()) {
            loginMethodId = environmentService.resolveCaseLoginMethodId(null, request.getEnvironmentId());
        }
        if (loginMethodId != null && !loginMethodId.isBlank()) {
            LoginMethod lm = loginMethodService.getById(loginMethodId);
            if (lm != null && !"none".equals(lm.getType()) && CaseExecutionService.isLoginEnabled(lm)) {
                ExecuteRequest.LoginMethodPayload payload = new ExecuteRequest.LoginMethodPayload();
                payload.setId(lm.getId());
                payload.setType(lm.getType());
                payload.setLoginUrl(lm.getLoginUrl());
                payload.setUsername(lm.getUsername());
                payload.setPassword(lm.getPassword());
                payload.setStepsNlp(lm.getStepsNlp());
                payload.setYamlScript(lm.getYamlScript());
                // 平台保存的登录缓存随请求下发；平台没有时不带
                payload.setCacheContent(lm.getCacheContent());
                executeRequest.setLoginMethod(payload);
                log.info("[CreateAndExecute] Login method injected: id={}, type={}, role={}", lm.getId(), lm.getType(), lm.getRoleName());
            }
        }

        // 参数与环境：仅含占位符时介入（环境取创建请求指定的用例环境，空 → 不使用环境）；平台不渲染，由执行引擎入口渲染
        CaseExecutionService.ParameterContext parameterContext = caseExecutionService.applyParameters(
                testCase, executeRequest, CaseExecutionService.ExecutionOptions.of(request.getEnvironmentId(), null), null);

        String executionId = null;
        String execError = null;
        try {
            log.info("[CreateAndExecute] Dispatching case: {}", caseId);
            executionId = executionDispatcher.dispatch(ExecutionDispatcher.DispatchCommand
                    .of(executeRequest, userId, request.getProjectId(), caseId, ExecutionDispatcher.TRIGGER_CREATE_AND_EXECUTE)
                    .record(caseContentHasher.hash(testCase), parameterContext)
                    .reportEnvironmentId(request.getEnvironmentId())
                    .reportTriggerType(com.smarttesting.platform.util.ReportConstants.TRIGGER_MANUAL));
        } catch (Exception e) {
            log.error("[CreateAndExecute] Dispatch failed for case: {}", caseId, e);
            execError = "Failed to submit execution to execute service: " + e.getMessage();
        }

        if (executionId == null) {
            // 用例已保存，但执行提交失败 → 设置 TestCase 状态为 FAILED
            testCase.setStatus("FAILED");
            testCase.setExecutedAt(LocalDateTime.now());
            testCaseService.updateById(testCase);

            log.warn("[CreateAndExecute] Case saved but execution submission failed: caseId={}, error={}", caseId, execError);

            CreateAndExecuteResponse result = new CreateAndExecuteResponse();
            result.setCaseId(caseId);
            result.setExecutionId(null);
            result.setSuccess(false);
            result.setError(execError != null ? execError : "Execute service response missing executionId");
            result.setPageDataConflicts(pageDataConflicts);
            return result;
        }

        log.info("[CreateAndExecute] Execution submitted: caseId={}, executionId={}", caseId, executionId);

        // Step 3: 返回成功结果
        CreateAndExecuteResponse result = new CreateAndExecuteResponse();
        result.setCaseId(caseId);
        result.setExecutionId(executionId);
        com.smarttesting.platform.entity.Report report = executionReportService.findByExecutionId(executionId);
        result.setReportId(report == null ? null : report.getId());
        result.setSuccess(true);
        result.setPageDataConflicts(pageDataConflicts);
        return result;
    }

    /**
     * 插件页面数据：按页面分组写入用例所选执行环境（来源记为插件录制）。
     * 没有选执行环境、环境不属于该项目时拒绝（→ 400）；环境里已有取值的字段保留原值，记入返回的冲突清单。
     */
    private List<String> importPageData(CreateAndExecuteRequest request) {
        if (request.getMidsceneJson() == null || request.getMidsceneJson().isEmpty()) return List.of();
        if (request.getEnvironmentId() == null || request.getEnvironmentId().isBlank()) {
            throw new IllegalArgumentException("页面数据需要写入执行环境，请选择执行环境");
        }
        Environment environment = environmentService.resolveEffective(request.getProjectId(), request.getEnvironmentId());
        List<String> conflicts = new ArrayList<>();
        for (Map.Entry<String, Map<String, String>> group : request.getMidsceneJson().entrySet()) {
            if (group.getValue() == null || group.getValue().isEmpty()) continue;
            EnvironmentService.PageDataImport imported = environmentService.putPageData(environment.getId(), group.getKey(), group.getValue());
            for (String field : imported.getConflicts()) conflicts.add(group.getKey() + "." + field);
        }
        log.info("[CreateAndExecute] Page data imported: environment={}, groups={}", environment.getId(), request.getMidsceneJson().keySet());
        return conflicts;
    }

    /**
     * 从 NLP 提取第一行作为用例名称
     */
    private String extractName(String nlp) {
        if (nlp == null || nlp.isBlank()) {
            return "Unnamed Test";
        }
        String firstLine = nlp.strip().split("\\r?\\n")[0];
        return firstLine.length() > 100 ? firstLine.substring(0, 100) : firstLine;
    }
}
