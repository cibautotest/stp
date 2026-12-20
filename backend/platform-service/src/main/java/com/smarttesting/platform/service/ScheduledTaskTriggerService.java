package com.smarttesting.platform.service;

import com.smarttesting.platform.entity.ScheduledTask;
import com.smarttesting.platform.entity.ScheduledTaskRun;
import com.smarttesting.platform.entity.TestCase;
import com.smarttesting.platform.entity.TestPlan;
import com.smarttesting.platform.mapper.ProjectMapper;
import com.smarttesting.platform.mapper.ScheduledTaskCaseMapper;
import com.smarttesting.platform.mapper.ScheduledTaskMapper;
import com.smarttesting.platform.mapper.ScheduledTaskRunMapper;
import com.smarttesting.platform.mapper.TestCaseMapper;
import com.smarttesting.platform.mapper.TestPlanCaseMapper;
import com.smarttesting.platform.mapper.TestPlanMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 定时任务单次触发：解析目标用例 → 校验执行机 → 提交批次 → 交给 watcher 收口。
 *
 * 与手动执行共用同一条用例提交通道（batchId 语义、缓存回写、录制脚本回写都一致）。
 */
@Service
public class ScheduledTaskTriggerService {

    private static final Logger log = LoggerFactory.getLogger(ScheduledTaskTriggerService.class);

    public static final String SOURCE_CRON = "CRON";
    public static final String SOURCE_MANUAL = "MANUAL";

    @Resource
    private ScheduledTaskMapper scheduledTaskMapper;

    @Resource
    private ScheduledTaskCaseMapper scheduledTaskCaseMapper;

    @Resource
    private ScheduledTaskRunMapper scheduledTaskRunMapper;

    @Resource
    private TestPlanMapper testPlanMapper;

    @Resource
    private TestPlanCaseMapper testPlanCaseMapper;

    @Resource
    private TestCaseMapper testCaseMapper;

    @Resource
    private ProjectMapper projectMapper;

    @Resource
    private ExecutionDispatcher executionDispatcher;

    @Resource
    private CaseExecutionService caseExecutionService;

    @Resource
    private ScheduledTaskRunWatcher scheduledTaskRunWatcher;

    @Resource
    private ScheduledTaskQuartzSyncService scheduledTaskQuartzSyncService;

    @Resource
    private PlanExecutionService planExecutionService;

    @Resource
    private ExecutionReportService executionReportService;

    /**
     * 触发一次定时任务。
     *
     * @param taskId        任务ID
     * @param triggerSource CRON / MANUAL
     * @return 本次运行实例（任务不存在或已禁用时返回 null）
     */
    public ScheduledTaskRun trigger(String taskId, String triggerSource) {
        ScheduledTask task = scheduledTaskMapper.selectById(taskId);
        if (task == null) {
            log.warn("[ScheduledTask] Task {} not found, trigger skipped", taskId);
            return null;
        }
        if (!Boolean.TRUE.equals(task.getEnabled())) {
            log.info("[ScheduledTask] Task {} disabled, trigger skipped", taskId);
            return null;
        }

        // 1. 重叠检查：上一轮未结束则本次跳过并留痕
        ScheduledTaskRun running = scheduledTaskRunMapper.selectRunningByTaskId(taskId);
        if (running != null) {
            return recordSkipped(task, triggerSource, running.getBatchId());
        }

        // 2. 项目是否存在
        if (projectMapper.selectById(task.getProjectId()) == null) {
            ScheduledTaskRun run = failBeforeSubmit(task, triggerSource, "FAILED", "项目已删除，定时任务已自动禁用");
            disableTask(task);
            return run;
        }

        // 3. 解析目标用例（已删除用例自动剔除）
        CaseResolution resolution = resolveCases(task);
        if (resolution.caseIds.isEmpty()) {
            return failBeforeSubmit(task, triggerSource, resolution.status, resolution.note());
        }

        // 4. 校验执行环境（本地执行机：解析地址；平台节点：已发布镜像与模型）
        try {
            String planDispatchMode = null;
            if ("PLAN".equals(resolution.targetType) && resolution.plan != null) {
                com.smarttesting.platform.model.CaseExecutionConfig planConfig =
                        com.smarttesting.platform.model.CaseExecutionConfig.parse(resolution.plan.getExecutionConfig());
                if (planConfig != null) {
                    planDispatchMode = com.smarttesting.platform.model.CaseExecutionConfig
                            .effective(resolution.plan.getExecutionConfig(), false).getDispatchMode();
                }
            }
            if (planDispatchMode != null) {
                executionDispatcher.assertExecutable(task.getOwnerUserId(), task.getProjectId(), planDispatchMode);
            } else {
                executionDispatcher.assertExecutable(task.getOwnerUserId(), task.getProjectId());
            }
        } catch (RuntimeException e) {
            return failBeforeSubmit(task, triggerSource, "FAILED", "执行环境未就绪：" + e.getMessage());
        }

        // 5. 建运行实例并提交批次
        String batchId = PlanExecutionService.generateBatchId();
        ScheduledTaskRun run = new ScheduledTaskRun();
        run.setTaskId(taskId);
        run.setBatchId(batchId);
        run.setTriggerSource(triggerSource);
        run.setStatus("RUNNING");
        run.setTotalCases(resolution.caseIds.size());
        run.setSuccessCount(0);
        run.setFailedCount(0);
        run.setTriggerTime(LocalDateTime.now());
        run.setErrorMessage(resolution.note());
        scheduledTaskRunMapper.insert(run);

        // 定时任务（含立即执行）统一记为 scheduled 执行方式
        String reportTrigger = com.smarttesting.platform.util.ReportConstants.TRIGGER_SCHEDULED;
        int submitted = 0;
        String firstSubmitError = null;
        com.smarttesting.platform.entity.Report batchReport = null;
        if ("PLAN".equals(resolution.targetType) && resolution.plan != null) {
            com.smarttesting.platform.entity.PlanReport planReport;
            try {
                planReport = planExecutionService.preparePlanExecution(
                        resolution.plan, batchId, task.getOwnerUserId(), task.getEnvironmentId(), reportTrigger, resolution.caseIds);
            } catch (RuntimeException e) {
                finishFailed(run, task, "准备计划执行失败：" + e.getMessage());
                return run;
            }
            try {
                List<com.smarttesting.platform.entity.Report> caseReports =
                        executionReportService.listByPlanReportId(planReport.getId());
                String planExecutionConfig = resolution.plan.getExecutionConfig();
                String effectiveEnv = planReport.getEnvironmentId() != null
                        ? planReport.getEnvironmentId() : task.getEnvironmentId();
                for (com.smarttesting.platform.entity.Report report : caseReports) {
                    try {
                        caseExecutionService.executeWithReport(report.getCaseId(), null, batchId, Boolean.TRUE,
                                task.getOwnerUserId(), null,
                                CaseExecutionService.ExecutionOptions.of(effectiveEnv, null),
                                task.getPlanId(), caseReports.size(), report.getId(), planReport.getId(),
                                reportTrigger, planExecutionConfig);
                        submitted++;
                    } catch (Exception e) {
                        log.error("[ScheduledTask] Submit case {} failed for task {}", report.getCaseId(), taskId, e);
                        if (firstSubmitError == null) firstSubmitError = e.getMessage();
                        executionReportService.completeReport(String.valueOf(report.getId()), null,
                                com.smarttesting.platform.util.ReportConstants.STATUS_ERROR, null, null,
                                "提交执行失败：" + e.getMessage(), null, LocalDateTime.now());
                        executionDispatcher.recordSubmitFailure(report.getCaseId(), task.getProjectId(), batchId, e.getMessage());
                    }
                }
            } finally {
                executionDispatcher.sealBatch(batchId);
            }
        } else {
            batchReport = executionReportService.createBatchReport(task.getProjectId(), batchId, task.getOwnerUserId(),
                    reportTrigger, task.getEnvironmentId(), null);
            try {
                for (String caseId : resolution.caseIds) {
                    try {
                        caseExecutionService.executeWithReport(caseId, null, batchId, Boolean.TRUE,
                                task.getOwnerUserId(), null,
                                CaseExecutionService.ExecutionOptions.of(task.getEnvironmentId(), null),
                                null, null, null, null, reportTrigger);
                        submitted++;
                    } catch (Exception e) {
                        log.error("[ScheduledTask] Submit case {} failed for task {}", caseId, taskId, e);
                        if (firstSubmitError == null) firstSubmitError = e.getMessage();
                    }
                }
            } finally {
                executionDispatcher.sealBatch(batchId);
            }
        }

        if (submitted == 0) {
            String message = "全部用例提交失败：" + (firstSubmitError == null ? "未知原因" : firstSubmitError);
            if (batchReport != null && batchReport.getId() != null) {
                executionReportService.completeReport(String.valueOf(batchReport.getId()), null,
                        com.smarttesting.platform.util.ReportConstants.STATUS_ERROR, null, null, message, null, LocalDateTime.now());
            }
            finishFailed(run, task, message);
            return run;
        }

        // 6. 回写任务运行态，交给 watcher 收口
        String submitNote = resolution.note();
        if (submitted < resolution.caseIds.size()) {
            String failNote = (resolution.caseIds.size() - submitted) + " 条用例提交失败";
            submitNote = submitNote == null || submitNote.isBlank() ? failNote : submitNote + "；" + failNote;
        }
        if (submitNote != null && !submitNote.isBlank()) {
            ScheduledTaskRun runPatch = new ScheduledTaskRun();
            runPatch.setId(run.getId());
            runPatch.setErrorMessage(submitNote);
            scheduledTaskRunMapper.updateById(runPatch);
            run.setErrorMessage(submitNote);
        }
        patchTask(taskId, patch -> {
            patch.setLastRunAt(run.getTriggerTime());
            patch.setLastRunStatus("RUNNING");
            patch.setLastBatchId(batchId);
            patch.setLastError("");
        });

        log.info("[ScheduledTask] Task {} triggered ({}), batch={}, {} case(s) submitted",
                taskId, triggerSource, batchId, submitted);
        scheduledTaskRunWatcher.watch(run, task.getName(), "PLAN".equals(resolution.targetType) ? task.getPlanId() : null);
        return run;
    }

    /**
     * 解析本次要执行的用例集合（快照顺序；已删除用例剔除并记录说明）。
     */
    private CaseResolution resolveCases(ScheduledTask task) {
        String targetType = task.getTargetType() == null ? "CASE" : task.getTargetType().toUpperCase();
        if ("PLAN".equals(targetType)) {
            TestPlan plan = task.getPlanId() == null ? null : testPlanMapper.selectById(task.getPlanId());
            if (plan == null) {
                return new CaseResolution("PLAN", List.of(), "测试计划已删除", "FAILED", null);
            }
            return pruneDeleted(testPlanCaseMapper.selectCaseIdsByPlanId(task.getPlanId()), "PLAN", plan);
        }
        return pruneDeleted(scheduledTaskCaseMapper.selectCaseIdsByTaskId(task.getId()), "CASE", null);
    }

    private CaseResolution pruneDeleted(List<String> caseIds, String targetType, TestPlan plan) {
        if (caseIds == null || caseIds.isEmpty()) {
            return new CaseResolution(targetType, List.of(), "任务内暂无用例", "NO_CASES", plan);
        }
        Set<String> uniqueIds = new LinkedHashSet<>(caseIds);
        List<TestCase> existing = testCaseMapper.selectBatchIds(uniqueIds);
        Set<String> existingIds = existing.stream().map(TestCase::getId).collect(Collectors.toSet());
        List<String> effective = uniqueIds.stream().filter(existingIds::contains).collect(Collectors.toList());
        int pruned = uniqueIds.size() - effective.size();
        String note = pruned > 0 ? "已剔除 " + pruned + " 条已删除用例" : null;
        if (effective.isEmpty()) {
            return new CaseResolution(targetType, List.of(), note, "NO_CASES", plan);
        }
        return new CaseResolution(targetType, new ArrayList<>(effective), note, null, plan);
    }

    private ScheduledTaskRun recordSkipped(ScheduledTask task, String triggerSource, String runningBatchId) {
        LocalDateTime now = LocalDateTime.now();
        ScheduledTaskRun run = new ScheduledTaskRun();
        run.setTaskId(task.getId());
        run.setBatchId(runningBatchId);
        run.setTriggerSource(triggerSource);
        run.setStatus("SKIPPED");
        run.setTotalCases(0);
        run.setSuccessCount(0);
        run.setFailedCount(0);
        run.setTriggerTime(now);
        run.setFinishedAt(now);
        run.setErrorMessage("上一轮运行尚未结束（批次 " + runningBatchId + "），本次跳过");
        scheduledTaskRunMapper.insert(run);

        patchTask(task.getId(), patch -> {
            patch.setLastSkippedAt(now);
            patch.setLastRunStatus("SKIPPED");
        });
        log.warn("[ScheduledTask] Task {} skipped because batch {} still running", task.getId(), runningBatchId);
        return run;
    }

    private ScheduledTaskRun failBeforeSubmit(ScheduledTask task, String triggerSource, String status, String message) {
        LocalDateTime now = LocalDateTime.now();
        ScheduledTaskRun run = new ScheduledTaskRun();
        run.setTaskId(task.getId());
        run.setTriggerSource(triggerSource);
        run.setStatus(status == null ? "FAILED" : status);
        run.setTotalCases(0);
        run.setSuccessCount(0);
        run.setFailedCount(0);
        run.setTriggerTime(now);
        run.setFinishedAt(now);
        run.setErrorMessage(message);
        scheduledTaskRunMapper.insert(run);

        patchTask(task.getId(), patch -> {
            patch.setLastRunAt(now);
            patch.setLastRunStatus(run.getStatus());
            patch.setLastError(message);
        });
        log.warn("[ScheduledTask] Task {} not executed: {}", task.getId(), message);
        return run;
    }

    private void finishFailed(ScheduledTaskRun run, ScheduledTask task, String message) {
        run.setStatus("FAILED");
        run.setFinishedAt(LocalDateTime.now());
        run.setFailedCount(run.getTotalCases());
        run.setErrorMessage(message);
        scheduledTaskRunMapper.updateById(run);
        patchTask(task.getId(), patch -> {
            patch.setLastRunStatus("FAILED");
            patch.setLastError(message);
        });
    }

    /**
     * 只更新需要变化的字段（MP updateById 忽略 null，成功时用空串清除上次错误摘要）。
     */
    private void patchTask(String taskId, java.util.function.Consumer<ScheduledTask> mutator) {
        ScheduledTask patch = new ScheduledTask();
        patch.setId(taskId);
        mutator.accept(patch);
        patch.setUpdatedAt(LocalDateTime.now());
        scheduledTaskMapper.updateById(patch);
    }

    private void disableTask(ScheduledTask task) {
        patchTask(task.getId(), patch -> patch.setEnabled(false));
        scheduledTaskQuartzSyncService.remove(task.getId());
    }

    /**
     * 用例解析结果：目标类型、有效用例、说明（剔除/为空原因）、为空时的运行状态。
     */
    private static final class CaseResolution {
        private final String targetType;
        private final List<String> caseIds;
        private final String note;
        private final String status;
        private final TestPlan plan;

        private CaseResolution(String targetType, List<String> caseIds, String note, String status, TestPlan plan) {
            this.targetType = targetType;
            this.caseIds = caseIds;
            this.note = note;
            this.status = status;
            this.plan = plan;
        }

        private String note() {
            return note == null ? "" : note;
        }
    }
}
