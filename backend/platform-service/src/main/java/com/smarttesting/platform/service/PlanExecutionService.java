package com.smarttesting.platform.service;

import com.smarttesting.platform.entity.Environment;
import com.smarttesting.platform.entity.PlanReport;
import com.smarttesting.platform.entity.Report;
import com.smarttesting.platform.entity.TestCase;
import com.smarttesting.platform.entity.TestPlan;
import com.smarttesting.platform.mapper.TestCaseMapper;
import com.smarttesting.platform.mapper.TestPlanCaseMapper;
import com.smarttesting.platform.model.CaseExecutionConfig;
import com.smarttesting.platform.util.ReportConstants;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 计划执行服务：
 * 准备阶段同步创建计划报告与全部用例报告（pending）→ 异步提交计划内用例 →
 * 批次完成检测、合并报告与计划结果/计划报告收尾由 {@link BatchFinalizationService} / {@link PlanReportService} 完成。
 */
@Service
public class PlanExecutionService {

    private static final Logger log = LoggerFactory.getLogger(PlanExecutionService.class);

    @Resource
    private TestPlanService testPlanService;

    @Resource
    private CaseExecutionService caseExecutionService;

    @Resource
    private TestPlanCaseMapper testPlanCaseMapper;

    @Resource
    private TestCaseMapper testCaseMapper;

    @Resource
    private ExecutionDispatcher executionDispatcher;

    @Resource
    private ExecutionReportService executionReportService;

    @Resource
    private PlanReportService planReportService;

    @Resource
    private EnvironmentService environmentService;

    /**
     * 异步执行测试计划（兼容旧入口）：创建计划报告与用例报告后提交所有用例。
     */
    @Async
    public void executePlanAsync(String planId, String batchId) {
        executePlanAsync(planId, batchId, null);
    }

    @Async
    public void executePlanAsync(String planId, String batchId, Long userId) {
        executePlanAsync(planId, batchId, userId, null);
    }

    @Async
    public void executePlanAsync(String planId, String batchId, Long userId, String environmentId) {
        TestPlan plan = testPlanService.getById(planId);
        if (plan == null) {
            log.warn("[PlanExecution] Plan {} not found, skipping", planId);
            return;
        }
        List<String> caseIds = testPlanCaseMapper.selectCaseIdsByPlanId(planId);
        if (caseIds.isEmpty()) {
            log.warn("[PlanExecution] Plan {} has no cases, skipping", planId);
            updatePlanResult(planId, batchId, 0, 0);
            return;
        }
        PlanReport planReport = preparePlanExecution(plan, batchId, userId, environmentId,
                ReportConstants.TRIGGER_MANUAL, caseIds);
        submitPreparedPlanCases(planReport, planId, batchId, userId, environmentId, ReportConstants.TRIGGER_MANUAL);
    }

    /**
     * 同步准备：创建计划报告（running）与每个用例的报告（pending），返回计划报告。
     */
    @Transactional(rollbackFor = Exception.class)
    public PlanReport preparePlanExecution(TestPlan plan, String batchId, Long userId, String environmentId,
                                           String triggerType, List<String> caseIds) {
        List<TestCase> cases = new ArrayList<>();
        if (caseIds != null) {
            for (String caseId : caseIds) {
                TestCase tc = testCaseMapper.selectById(caseId);
                if (tc != null) cases.add(tc);
            }
        }
        String effectiveEnv = effectivePlanEnvironmentId(plan, environmentId);
        String planConfig = plan.getExecutionConfig();
        PlanReport planReport = planReportService.createPlanReport(plan, batchId, userId, triggerType,
                effectiveEnv, cases.size());
        for (TestCase tc : cases) {
            String envId = resolveCaseEnvironmentId(tc, effectiveEnv);
            String caseExecutionConfig = planConfig != null && !planConfig.isBlank() ? planConfig : tc.getExecutionConfig();
            executionReportService.createCaseReport(tc, userId, triggerType, envId, planReport.getId(),
                    batchId, ReportConstants.STATUS_PENDING, caseExecutionConfig);
        }
        log.info("[PlanExecution] 计划执行已准备: planReportId={}, planId={}, batchId={}, cases={}",
                planReport.getId(), plan.getId(), batchId, cases.size());
        return planReport;
    }

    /**
     * 提交已准备好的计划用例（按报告顺序）；同步执行，可被定时任务直接调用。
     */
    public void submitPreparedPlanCases(PlanReport planReport, String planId, String batchId, Long userId,
                                        String environmentId, String triggerType) {
        List<Report> caseReports = executionReportService.listByPlanReportId(planReport.getId());
        int total = caseReports.size();
        TestPlan plan = testPlanService.getById(planId);
        String planExecutionConfig = plan != null ? plan.getExecutionConfig() : null;
        String effectiveEnvironmentId = planReport.getEnvironmentId() != null
                ? planReport.getEnvironmentId() : environmentId;
        log.info("[PlanExecution] Starting plan {} execution, {} cases, batchId={}, planReportId={}, hasPlanConfig={}, env={}",
                planId, total, batchId, planReport.getId(),
                planExecutionConfig != null && !planExecutionConfig.isBlank(), effectiveEnvironmentId);
        int submitFailed = 0;
        try {
            for (Report report : caseReports) {
                try {
                    String executionId = caseExecutionService.executeWithReport(
                            report.getCaseId(), null, batchId, null, userId, null,
                            CaseExecutionService.ExecutionOptions.of(effectiveEnvironmentId, null),
                            planId, total, report.getId(), planReport.getId(), triggerType, planExecutionConfig);
                    log.info("[PlanExecution] Case {} submitted, executionId={}, reportId={}",
                            report.getCaseId(), executionId, report.getId());
                } catch (Exception e) {
                    log.error("[PlanExecution] Failed to submit case {} in plan {}", report.getCaseId(), planId, e);
                    submitFailed++;
                    executionReportService.completeReport(String.valueOf(report.getId()), null,
                            ReportConstants.STATUS_ERROR, null, null, "提交执行失败：" + e.getMessage(), null, LocalDateTime.now());
                    executionDispatcher.recordSubmitFailure(report.getCaseId(), planReport.getProjectId(), batchId, e.getMessage());
                }
            }
        } finally {
            executionDispatcher.sealBatch(batchId);
        }
        if (submitFailed == total) {
            log.error("[PlanExecution] All {} cases submission failed for plan {}", total, planId);
        }
        log.info("[PlanExecution] Phase 1 done: {}/{} cases submitted, {} failed; completion is handled by batch finalization",
                total - submitFailed, total, submitFailed);
    }

    /**
     * 异步提交已准备好的计划用例（控制器入口使用，保证 prepare 同步落库后立即返回）。
     */
    @Async
    public void submitPreparedPlanCasesAsync(PlanReport planReport, String planId, String batchId, Long userId,
                                             String environmentId, String triggerType) {
        submitPreparedPlanCases(planReport, planId, batchId, userId, environmentId, triggerType);
    }

    /**
     * 计划执行环境：计划执行配置里配置了环境时以计划为准；否则用本次请求指定的环境；都为空时沿用各用例自己的环境。
     */
    private String effectivePlanEnvironmentId(TestPlan plan, String requestedEnvironmentId) {
        CaseExecutionConfig planConfig = CaseExecutionConfig.parse(plan.getExecutionConfig());
        if (planConfig != null && planConfig.getEnvironmentId() != null && !planConfig.getEnvironmentId().isBlank()) {
            return planConfig.getEnvironmentId().trim();
        }
        return requestedEnvironmentId == null || requestedEnvironmentId.isBlank() ? null : requestedEnvironmentId.trim();
    }

    private String resolveCaseEnvironmentId(TestCase testCase, String requestedEnvironmentId) {
        Environment env = environmentService.resolveForCase(testCase.getProjectId(), requestedEnvironmentId,
                testCase.getEnvironmentId());
        return env != null ? env.getId() : null;
    }

    /**
     * 更新计划的执行历史字段（供定时任务等外部触发方复用）
     */
    public void updatePlanExecutionResult(String planId, String batchId, int failedCount, int total) {
        updatePlanResult(planId, batchId, failedCount, total);
    }

    /**
     * 更新计划的执行历史字段
     */
    private void updatePlanResult(String planId, String batchId, int failedCount, int total) {
        TestPlan plan = testPlanService.getById(planId);
        if (plan == null) {
            log.warn("[PlanExecution] Plan {} not found, cannot update result", planId);
            return;
        }

        plan.setLastExecutedAt(LocalDateTime.now());
        plan.setLastBatchId(batchId);

        if (total == 0) {
            plan.setLastExecutionResult("NO_CASES");
        } else if (failedCount == 0) {
            plan.setLastExecutionResult("PASSED");
        } else if (failedCount == total) {
            plan.setLastExecutionResult("FAILED");
        } else {
            plan.setLastExecutionResult(failedCount + "_FAILED");
        }

        testPlanService.updateById(plan);
        log.info("[PlanExecution] Plan {} result updated: {}, batchId={}", planId, plan.getLastExecutionResult(), batchId);
    }

    /**
     * 生成唯一的 batchId
     */
    public static String generateBatchId() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 16);
    }
}
