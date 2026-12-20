package com.smarttesting.platform.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.smarttesting.platform.entity.ExecutionJob;
import com.smarttesting.platform.entity.ExecutionRecord;
import com.smarttesting.platform.entity.PlanReport;
import com.smarttesting.platform.entity.Report;
import com.smarttesting.platform.entity.TestCase;
import com.smarttesting.platform.mapper.ApiExchangeMapper;
import com.smarttesting.platform.mapper.ExecutionRecordMapper;
import com.smarttesting.platform.mapper.ReportMapper;
import com.smarttesting.platform.mapper.TestCaseMapper;
import com.smarttesting.platform.model.MergeReportRequest;
import com.smarttesting.platform.model.MergeReportResponse;
import com.smarttesting.platform.util.ReportConstants;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 批次收尾：每 5 秒扫描最近 24 小时内尚无合并报告的批次，全部用例到终态后生成合并报告。
 * - 测试计划批次：合并报告地址回写 plan_reports，不往 reports 写 BATCH 记录；
 * - 手动批量 / 定时用例集批次：更新预创建的 reports.type='BATCH' 报告（无预创建记录时兼容插入）。
 */
@Service
public class BatchFinalizationService {

    private static final Logger log = LoggerFactory.getLogger(BatchFinalizationService.class);
    private static final Set<String> TERMINAL = Set.of("SUCCESS", "FAILED");

    @Resource
    private ExecutionRecordMapper executionRecordMapper;

    @Resource
    private ReportMapper reportMapper;

    @Resource
    private TestCaseMapper testCaseMapper;

    @Resource
    private ApiExchangeMapper apiExchangeMapper;

    @Resource
    private JobQueueService jobQueueService;

    @Resource
    private ExecuteServiceGateway executeServiceGateway;

    @Resource
    private PlanExecutionService planExecutionService;

    @Resource
    private PlanReportService planReportService;

    @Value("${reports.storage-directory:./data/reports}")
    private String storageDirectory;

    @Scheduled(fixedDelay = 5000)
    public void scan() {
        LocalDateTime since = LocalDateTime.now().minusHours(24);
        for (String batchId : executionRecordMapper.selectRecentBatchIds(since)) {
            try {
                finalizeBatch(batchId);
            } catch (Exception e) {
                log.error("[BatchFinalization] 批次 {} 收尾失败", batchId, e);
            }
        }
    }

    /**
     * 批次全部用例已到终态（平台节点链路还要求作业已到终态）且尚无合并报告时收尾。
     * 返回是否在本次调用中生成了合并结果。
     */
    public boolean finalizeBatch(String batchId) {
        List<ExecutionRecord> records = executionRecordMapper.selectByBatchId(batchId);
        if (records.isEmpty() || !isFinalizable(records)) return false;

        ExecutionJob job = jobQueueService.findBatchJob(batchId);
        boolean planBatch = job != null && job.getPlanId() != null && !job.getPlanId().isBlank();
        PlanReport planReport = planBatch ? planReportService.findByBatchId(batchId) : null;
        Report existingBatchReport = planBatch ? null : findBatchReport(batchId);

        if (planBatch && planReport != null) {
            if (planReport.getResult() != null || planReport.getMergedReportPath() != null) return false;
        } else if (!planBatch) {
            if (existingBatchReport != null
                    && (existingBatchReport.getStatus() == null || ReportConstants.isTerminal(existingBatchReport.getStatus()))) {
                return false;
            }
        } else {
            // 计划批次但没有计划报告（历史/异常数据）：按旧逻辑补写 BATCH 报告
            planBatch = false;
        }

        String mergedReportPath = null;
        String mergedReportUrl = null;
        if (job != null && job.getEngineVersion() != null) {
            // 平台节点链路：合并报告由作业容器上传，文件标识为 batch-<batchId>
            String reportId = JobQueueService.mergedReportId(batchId);
            if (Files.isRegularFile(Path.of(storageDirectory).toAbsolutePath().normalize().resolve(reportId + ".html"))) {
                mergedReportPath = reportId;
                mergedReportUrl = "/api/platform/reports/content/" + reportId;
            } else {
                log.warn("[BatchFinalization] 批次 {} 的合并报告未上传，批次报告不带合并地址", batchId);
            }
        } else {
            // 本地执行机链路：请求执行机合并
            MergeReportRequest mergeRequest = new MergeReportRequest();
            mergeRequest.setExecutionIds(records.stream().map(ExecutionRecord::getExecutionId).collect(Collectors.toList()));
            mergeRequest.setBatchName(JobQueueService.mergedReportId(batchId));
            try {
                MergeReportResponse mergeResponse = executeServiceGateway.mergeReports(records.get(0).getExecuteServiceUrl(), mergeRequest);
                if (mergeResponse != null && Boolean.TRUE.equals(mergeResponse.getSuccess())) {
                    mergedReportPath = mergeResponse.getMergedReportPath();
                    mergedReportUrl = mergeResponse.getMergedReportUrl();
                }
            } catch (Exception e) {
                log.error("[BatchFinalization] 请求执行机合并报告失败: batchId={}", batchId, e);
            }
            if (mergedReportUrl == null) {
                log.error("[BatchFinalization] 批次 {} 合并报告失败，批次报告不带合并地址", batchId);
            }
        }

        long successCount = records.stream().filter(r -> "SUCCESS".equals(r.getStatus())).count();
        long failedCount = records.stream().filter(r -> "FAILED".equals(r.getStatus())).count();
        long totalDuration = records.stream().filter(r -> r.getDuration() != null).mapToLong(ExecutionRecord::getDuration).sum();
        String finalStatus = failedCount == 0 ? ReportConstants.STATUS_SUCCESS : ReportConstants.STATUS_ERROR;

        if (planBatch && planReport != null) {
            planReportService.attachMergedReport(batchId, mergedReportPath, mergedReportUrl);
            int total = job.getExpectedTotal() == null || job.getExpectedTotal() <= 0 ? records.size() : job.getExpectedTotal();
            planExecutionService.updatePlanExecutionResult(job.getPlanId(), batchId, Math.max(total - (int) successCount, 0), total);
            log.info("[BatchFinalization] 计划批次 {} 已收尾: success={}, failed={}, merged={}", batchId, successCount, failedCount, mergedReportUrl);
            return true;
        }

        String projectId = null;
        String batchNlp = null;
        for (ExecutionRecord r : records) {
            TestCase tc = testCaseMapper.selectById(r.getCaseId());
            if (tc != null) {
                projectId = tc.getProjectId();
                batchNlp = tc.getNlp();
                break;
            }
        }

        Report batchReport;
        if (existingBatchReport != null) {
            batchReport = existingBatchReport;
            Report patch = new Report();
            patch.setId(existingBatchReport.getId());
            patch.setStatus(finalStatus);
            patch.setDuration(totalDuration);
            patch.setMergedReportPath(mergedReportPath);
            patch.setResult(mergedReportUrl);
            patch.setFinishedAt(LocalDateTime.now());
            if (existingBatchReport.getProjectId() == null) patch.setProjectId(projectId);
            if (existingBatchReport.getNlp() == null) patch.setNlp(batchNlp);
            reportMapper.updateById(patch);
        } else {
            batchReport = new Report();
            batchReport.setCaseId("");
            batchReport.setBatchId(batchId);
            batchReport.setType(ReportConstants.TYPE_BATCH);
            batchReport.setName(ReportConstants.batchReportName(LocalDateTime.now()));
            batchReport.setProjectId(projectId);
            batchReport.setStatus(finalStatus);
            batchReport.setDuration(totalDuration);
            batchReport.setNlp(batchNlp);
            batchReport.setMergedReportPath(mergedReportPath);
            batchReport.setResult(mergedReportUrl);
            batchReport.setFinishedAt(LocalDateTime.now());
            batchReport.setCreatedAt(LocalDateTime.now());
            try {
                reportMapper.insert(batchReport);
            } catch (DuplicateKeyException e) {
                // 并发扫描或外部同时收尾：唯一索引保证只有一次生效
                return false;
            }
        }
        for (ExecutionRecord record : records) {
            apiExchangeMapper.updateReportIdByExecutionId(record.getExecutionId(), batchReport.getId());
        }
        log.info("[BatchFinalization] 批次 {} 已收尾: success={}, failed={}, merged={}", batchId, successCount, failedCount, mergedReportUrl);
        return true;
    }

    /** 全部记录到终态，且（平台节点链路）作业已到终态 */
    boolean isFinalizable(List<ExecutionRecord> records) {
        for (ExecutionRecord r : records) {
            if (!TERMINAL.contains(r.getStatus())) return false;
        }
        boolean onPlatform = false;
        for (ExecutionRecord r : records) {
            if (r.getJobId() != null) onPlatform = true;
        }
        if (!onPlatform) return true;
        ExecutionJob job = jobQueueService.findBatchJob(records.get(0).getBatchId());
        return job != null && job.isTerminal();
    }

    Report findBatchReport(String batchId) {
        return reportMapper.selectOne(new LambdaQueryWrapper<Report>()
                .eq(Report::getBatchId, batchId)
                .eq(Report::getType, ReportConstants.TYPE_BATCH)
                .last("LIMIT 1"));
    }
}
