package com.smarttesting.platform.service;

import com.smarttesting.platform.entity.ExecutionRecord;
import com.smarttesting.platform.entity.ScheduledTask;
import com.smarttesting.platform.entity.ScheduledTaskRun;
import com.smarttesting.platform.mapper.ExecutionRecordMapper;
import com.smarttesting.platform.mapper.ScheduledTaskMapper;
import com.smarttesting.platform.mapper.ScheduledTaskRunMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 定时任务批次收口：等待批次内所有用例执行完成 → 合并报告 → 回写运行实例与任务/计划结果。
 */
@Service
public class ScheduledTaskRunWatcher {

    private static final Logger log = LoggerFactory.getLogger(ScheduledTaskRunWatcher.class);

    private static final long POLL_INTERVAL_MS = 5000;
    private static final long MAX_WAIT_MS = 60 * 60 * 1000;

    @Resource
    private ExecutionRecordMapper executionRecordMapper;

    @Resource
    private ScheduledTaskRunMapper scheduledTaskRunMapper;

    @Resource
    private ScheduledTaskMapper scheduledTaskMapper;

    @Resource
    private BatchExecutionService batchExecutionService;

    @Resource
    private PlanExecutionService planExecutionService;

    /**
     * @param run       本次运行实例（已落库，batchId 已回填）
     * @param taskName  任务名（合并报告命名用）
     * @param planId    计划类任务的计划ID（非计划类为 null）
     */
    @Async("scheduledTaskExecutor")
    public void watch(ScheduledTaskRun run, String taskName, String planId) {
        String batchId = run.getBatchId();
        if (batchId == null || batchId.isBlank()) {
            log.warn("[ScheduledTask] Run {} has no batchId, nothing to watch", run.getId());
            return;
        }

        long startTime = System.currentTimeMillis();
        while (System.currentTimeMillis() - startTime < MAX_WAIT_MS) {
            try {
                Thread.sleep(POLL_INTERVAL_MS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                log.warn("[ScheduledTask] Watcher interrupted for run {}", run.getId());
                break;
            }
            int runningCount = executionRecordMapper.countRunningByBatchId(batchId);
            if (runningCount == 0 && !executionRecordMapper.selectByBatchId(batchId).isEmpty()) {
                break;
            }
        }

        try {
            finish(run, taskName, planId);
        } catch (Exception e) {
            log.error("[ScheduledTask] Failed to finish run {} (batch {})", run.getId(), batchId, e);
        }
    }

    private void finish(ScheduledTaskRun run, String taskName, String planId) {
        String batchId = run.getBatchId();
        List<ExecutionRecord> records = executionRecordMapper.selectByBatchId(batchId);
        int total = run.getTotalCases() == null || run.getTotalCases() == 0 ? records.size() : run.getTotalCases();
        int success = (int) records.stream().filter(r -> "SUCCESS".equals(r.getStatus())).count();
        // 未提交成功或超时仍未完成的都计入失败，保证 success + failed = total
        int failed = Math.max(total - success, 0);

        String status = failed == 0 && success > 0 ? "SUCCESS" : "FAILED";
        LocalDateTime finishedAt = LocalDateTime.now();
        String errorMessage = run.getErrorMessage();
        if (failed > 0) {
            String failureNote = "本次 " + total + " 条用例中 " + failed + " 条失败（详见批次报告）";
            errorMessage = errorMessage == null || errorMessage.isBlank() ? failureNote : errorMessage + "；" + failureNote;
        }

        ScheduledTaskRun patch = new ScheduledTaskRun();
        patch.setId(run.getId());
        patch.setStatus(status);
        patch.setSuccessCount(success);
        patch.setFailedCount(failed);
        patch.setTotalCases(total);
        patch.setFinishedAt(finishedAt);
        patch.setErrorMessage(errorMessage);
        scheduledTaskRunMapper.updateById(patch);

        // 合并批次报告（幂等：同批次只合并一次）
        try {
            batchExecutionService.checkAndMergeBatch(batchId, taskName);
        } catch (Exception e) {
            log.error("[ScheduledTask] Merge batch {} failed for task {}", batchId, run.getTaskId(), e);
        }

        ScheduledTask taskPatch = new ScheduledTask();
        taskPatch.setId(run.getTaskId());
        taskPatch.setLastRunStatus(status);
        taskPatch.setLastBatchId(batchId);
        taskPatch.setLastError(failed > 0 ? errorMessage : "");
        taskPatch.setUpdatedAt(finishedAt);
        scheduledTaskMapper.updateById(taskPatch);

        if (planId != null && !planId.isBlank()) {
            try {
                planExecutionService.updatePlanExecutionResult(planId, batchId, failed, total);
            } catch (Exception e) {
                log.error("[ScheduledTask] Update plan {} result failed", planId, e);
            }
        }

        log.info("[ScheduledTask] Run {} finished: status={}, total={}, success={}, failed={}, {}s",
                run.getId(), status, total, success, failed,
                Duration.between(run.getTriggerTime(), finishedAt).getSeconds());
    }
}
