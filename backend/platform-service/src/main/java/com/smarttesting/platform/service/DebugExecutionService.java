package com.smarttesting.platform.service;

import com.smarttesting.platform.entity.Environment;
import com.smarttesting.platform.model.DebugExecuteRequest;
import com.smarttesting.platform.model.ExecuteRequest;
import com.smarttesting.platform.model.ExecuteResponse;
import com.smarttesting.platform.entity.ExecutionRecord;
import com.smarttesting.platform.mapper.ExecutionRecordMapper;
import com.smarttesting.platform.util.PlaceholderScanner;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.util.Arrays;
import java.util.concurrent.ConcurrentHashMap;

/** Executes unsaved drafts without creating a TestCase or execution record. */
@Service
public class DebugExecutionService {
    private static final Logger log = LoggerFactory.getLogger(DebugExecutionService.class);

    private final ConcurrentHashMap<String, String> executionServiceUrls = new ConcurrentHashMap<>();

    @Resource private ExecuteServiceUrlResolver executeServiceUrlResolver;
    @Resource private ExecuteServiceGateway executeServiceGateway;
    @Resource private ProjectExecutionSettingsService projectExecutionSettingsService;
    @Resource private EnvironmentService environmentService;
    @Resource private ParameterService parameterService;
    @Resource private ExecutionDispatcher executionDispatcher;
    @Resource private ExecutionRecordMapper executionRecordMapper;
    @Resource private ExecutionJobStateService executionJobStateService;
    @Resource private StepExpander stepExpander;

    public ExecuteResponse execute(DebugExecuteRequest request, Long userId) {
        ExecuteRequest executeRequest = new ExecuteRequest();
        executeRequest.setId("debug-" + java.util.UUID.randomUUID());
        executeRequest.setName(request.getName() == null || request.getName().isBlank() ? "未保存用例调试" : request.getName());
        // 统一步骤列表优先：有 steps 时派生 nlp（steps 为唯一真相源）
        boolean hasSteps = com.smarttesting.platform.util.Steps.hasSteps(request.getSteps());
        if (hasSteps) {
            String derivedNlp = com.smarttesting.platform.util.Steps.deriveNlp(request.getSteps());
            if (derivedNlp != null) executeRequest.setNlp(derivedNlp);
            else executeRequest.setNlp(request.getNlp());
        } else {
            executeRequest.setNlp(request.getNlp());
        }
        String mode = "YAML".equalsIgnoreCase(request.getExecutionMode()) ? "YAML" : "NLP";
        if ("YAML".equals(mode) && (request.getYamlScript() == null || request.getYamlScript().isBlank())) {
            throw new IllegalArgumentException("yaml脚本未生成");
        }
        executeRequest.setYamlScript(request.getYamlScript());
        if ("NLP".equals(mode) && hasSteps) {
            executeRequest.setSteps(com.smarttesting.platform.util.Steps.toPayloads(stepExpander.expandToJson(request.getSteps())));
        }
        if ("NLP".equals(mode) && request.getStepContexts() != null && !request.getStepContexts().isBlank()) {
            java.util.Map<Integer, String> normalized = com.smarttesting.platform.util.StepContexts.normalize(
                    request.getStepContexts(), com.smarttesting.platform.util.StepContexts.countNonEmptyLines(request.getNlp()));
            if (!normalized.isEmpty()) {
                java.util.Map<String, String> contextMap = new java.util.LinkedHashMap<>();
                for (java.util.Map.Entry<Integer, String> entry : normalized.entrySet()) {
                    contextMap.put(String.valueOf(entry.getKey()), entry.getValue());
                }
                executeRequest.setStepContexts(contextMap);
            }
        }
        executeRequest.setExecutionMode(mode);
        executeRequest.setTimeout(600000);
        executeRequest.setHeadless(request.getHeadless() != null ? request.getHeadless() : true);
        projectExecutionSettingsService.apply(request.getProjectId(), executeRequest);
        // 参数与环境：草稿无声明参数，占位符取 执行传入 > 环境变量；调试不落库、不写执行记录
        applyParameters(request, executeRequest);
        // 域名解析快照：调试选择的环境映射随请求带入平台节点作业容器；环境非法时忽略不阻断调试
        if (request.getEnvironmentId() != null && !request.getEnvironmentId().isBlank()) {
            try {
                Environment debugEnv = environmentService.resolveEffective(request.getProjectId(), request.getEnvironmentId());
                java.util.Map<String, String> hostMapping = EnvironmentService.hostMappingOf(debugEnv);
                if (!hostMapping.isEmpty()) executeRequest.setHostMapping(hostMapping);
            } catch (RuntimeException e) {
                log.warn("[DebugExecution] 解析调试环境失败（不携带域名解析）: projectId={}, envId={}, err={}",
                        request.getProjectId(), request.getEnvironmentId(), e.getMessage());
            }
        }
        // 统一派发：平台节点链路写账本并排队等节点领取；本地执行机链路沿用旧行为（不写账本，地址记在内存里）
        ExecutionDispatcher.DispatchCommand command = ExecutionDispatcher.DispatchCommand
                .of(executeRequest, userId, request.getProjectId(), executeRequest.getId(), ExecutionDispatcher.TRIGGER_DEBUG)
                .record(null, null)
                .withoutReport();
        String executionId = executionDispatcher.dispatch(command);
        // 本地不可达自动回退平台节点后，实际生效链路为 PLATFORM，不能再按本地地址记录
        if (command.getEffectiveRoute() != ExecutionDispatcher.Route.PLATFORM) {
            executionServiceUrls.put(executionId, executeServiceUrlResolver.resolve(userId, request.getProjectId()));
        }
        return new ExecuteResponse(executionId, "queued");
    }

    /** 草稿含占位符时解析参数并下发；环境 = 请求指定（须属于项目）→ 项目当前环境 */
    private void applyParameters(DebugExecuteRequest request, ExecuteRequest executeRequest) {
        boolean hasPlaceholder = PlaceholderScanner.containsAnyPlaceholder(
                executeRequest.getNlp(), executeRequest.getYamlScript(), executeRequest.getTargetUrl());
        if (!hasPlaceholder && executeRequest.getStepContexts() != null) {
            for (String text : executeRequest.getStepContexts().values()) {
                if (PlaceholderScanner.containsAnyPlaceholder(text)) {
                    hasPlaceholder = true;
                    break;
                }
            }
        }
        if (!hasPlaceholder) return;
        Environment env = environmentService.resolveEffective(request.getProjectId(), request.getEnvironmentId());
        // 用例变量取页面草稿（未保存的用例也能按草稿调试）
        java.util.List<String> texts = new java.util.ArrayList<>(Arrays.asList(
                executeRequest.getNlp(), executeRequest.getYamlScript()));
        if (executeRequest.getStepContexts() != null) texts.addAll(executeRequest.getStepContexts().values());
        ParameterService.Resolution resolution = parameterService.resolveForEnvironment(
                env, request.getParams(), request.getCaseVariables(), texts);
        executeRequest.setParams(resolution.getValues().isEmpty() ? null : resolution.getValues());
        executeRequest.setCacheKey(env != null ? "env_" + env.getId() : "base");
        if (!resolution.getUnresolved().isEmpty()) {
            log.warn("[DebugExecution] Unresolved placeholders: {}", resolution.getUnresolved());
        }
    }

    public String getExecuteServiceUrl(String executionId) {
        return executionServiceUrls.get(executionId);
    }

    public boolean cancel(String executionId) {
        // 平台节点链路：取消整个作业（排队中的立即取消，运行中的经心跳下发到节点）
        ExecutionRecord record = executionRecordMapper.selectByExecutionId(executionId);
        if (record != null && record.getJobId() != null) {
            return executionJobStateService.cancel(record.getJobId()) != null;
        }
        String executeServiceUrl = executionServiceUrls.get(executionId);
        if (executeServiceUrl == null) throw new IllegalArgumentException("调试任务不存在或已过期");
        Object response = executeServiceGateway.cancel(executeServiceUrl, executionId);
        executionServiceUrls.remove(executionId);
        return response != null;
    }
}
