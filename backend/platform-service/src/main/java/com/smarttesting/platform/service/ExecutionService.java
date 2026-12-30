package com.smarttesting.platform.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smarttesting.platform.entity.AiConfig;
import com.smarttesting.platform.entity.TestCase;
import com.smarttesting.platform.util.CaseContentDigest;
import com.smarttesting.platform.model.ExecuteRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;

/**
 * 测试执行服务
 * 协调 Platform 与 Execute Service 之间的任务调度
 */
@Service
public class ExecutionService {

    private static final Logger log = LoggerFactory.getLogger(ExecutionService.class);

    @Resource
    private ExecutionDispatcher executionDispatcher;

    @Resource
    private TestCaseService testCaseService;

    @Resource
    private AiConfigService aiConfigService;

    @Resource
    private ProjectExecutionSettingsService projectExecutionSettingsService;

    @Resource
    private CaseContentHasher caseContentHasher;

    /**
     * 触发测试执行
     */
    public Map<String, Object> executeTestCase(String caseId) {
        TestCase testCase = testCaseService.getById(caseId);
        if (testCase == null) {
            throw new IllegalArgumentException("Test case not found: " + caseId);
        }

        // 更新用例状态
        testCase.setStatus("RUNNING");
        testCase.setExecutedAt(LocalDateTime.now());
        testCaseService.updateById(testCase);

        // 保存 AI 配置快照
        AiConfig aiConfig = aiConfigService.getCurrentConfig();
        try {
            testCase.setAiConfigSnapshot(new ObjectMapper().writeValueAsString(aiConfig));
            testCaseService.updateById(testCase);
        } catch (JsonProcessingException e) {
            log.warn("Failed to save AI config snapshot", e);
        }

        // 构建 YAML
        String yaml = testCase.getYamlFlow();

        // 构建 Execute 请求
        ExecuteRequest request = new ExecuteRequest();
        request.setId(caseId);
        request.setName(extractName(testCase));
        request.setYamlScript(yaml);
        request.setNlp(testCase.getNlp());
        request.setExecutionMode("YAML");
        if (aiConfig != null) {
            request.setHeadless(aiConfig.getBrowserHeadless());
        }
        // 执行模型：平台配置了才下发，未配置时执行端沿用自身配置
        request.setExecutionModel(aiConfigService.resolveExecutionModel());
        projectExecutionSettingsService.apply(testCase.getProjectId(), request);

        // 异步提交到 Execute Service
        try {
            log.info("[Execute] Submitting task for case: {}", caseId);
            String executionId = executionDispatcher.dispatch(ExecutionDispatcher.DispatchCommand
                    .of(request, null, testCase.getProjectId(), caseId, ExecutionDispatcher.TRIGGER_SINGLE)
                    .record(caseContentHasher.hash(testCase), null));

            Map<String, Object> result = new HashMap<>();
            result.put("caseId", caseId);
            result.put("executionId", executionId);
            result.put("status", "queued");
            return result;
        } catch (Exception e) {
            log.error("[Execute] Failed to submit task to Execute service", e);
            testCase.setStatus("FAILED");
            testCaseService.updateById(testCase);
            throw new RuntimeException("Execute service is unavailable", e);
        }
    }

    private String extractName(TestCase testCase) {
        if (testCase.getName() != null && !testCase.getName().isBlank()) {
            return testCase.getName();
        }
        if (testCase.getNlp() != null && !testCase.getNlp().isBlank()) {
            String firstLine = testCase.getNlp().split("\n")[0];
            return firstLine.length() > 100 ? firstLine.substring(0, 100) : firstLine;
        }
        return "Unnamed Case";
    }
}
