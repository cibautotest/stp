package com.smarttesting.platform.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.smarttesting.platform.entity.ExecutionRecord;
import com.smarttesting.platform.entity.Project;
import com.smarttesting.platform.entity.Report;
import com.smarttesting.platform.entity.TestCase;
import com.smarttesting.platform.mapper.ExecutionRecordMapper;
import com.smarttesting.platform.mapper.ProjectMapper;
import com.smarttesting.platform.mapper.ReportMapper;
import com.smarttesting.platform.mapper.TestCaseMapper;
import com.smarttesting.platform.model.BatchExecuteResponse;
import com.smarttesting.platform.model.BatchProgressResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * 批量执行服务
 * 负责批量提交用例执行、进度查询、合并报告
 */
@Service
public class BatchExecutionService {

    private static final Logger log = LoggerFactory.getLogger(BatchExecutionService.class);

    @Resource
    private TestCaseMapper testCaseMapper;

    @Resource
    private ProjectMapper projectMapper;

    @Resource
    private ExecutionRecordMapper executionRecordMapper;

    @Resource
    private ReportMapper reportMapper;

    @Resource
    private CaseExecutionService caseExecutionService;

    @Resource
    private ExecutionDispatcher executionDispatcher;

    @Resource
    private BatchFinalizationService batchFinalizationService;

    @Resource
    private ExecutionReportService executionReportService;

    /**
     * 批量执行用例
     * 验证所有用例属于同一项目 → 生成 batchId → 逐个提交执行
     */
    public BatchExecuteResponse batchExecute(List<String> caseIds) {
        return batchExecute(caseIds, null);
    }

    public BatchExecuteResponse batchExecute(List<String> caseIds, Long userId) {
        return batchExecute(caseIds, userId, null);
    }

    /**
     * @param environmentId 本批次所用环境（空 → 各用例项目的当前环境）
     */
    public BatchExecuteResponse batchExecute(List<String> caseIds, Long userId, String environmentId) {
        if (caseIds == null || caseIds.isEmpty()) {
            throw new IllegalArgumentException("用例ID列表不能为空");
        }

        // 查询所有用例
        List<TestCase> cases = testCaseMapper.selectBatchIds(caseIds);
        if (cases.size() != caseIds.size()) {
            Set<String> foundIds = cases.stream().map(TestCase::getId).collect(Collectors.toSet());
            List<String> missing = caseIds.stream().filter(id -> !foundIds.contains(id)).collect(Collectors.toList());
            throw new IllegalArgumentException("以下用例不存在: " + missing);
        }

        // 验证所有用例属于同一项目
        Set<String> projectIds = cases.stream()
                .map(TestCase::getProjectId)
                .collect(Collectors.toSet());
        if (projectIds.size() > 1) {
            throw new IllegalArgumentException("批量执行仅支持同一项目下的用例");
        }

        String batchId = UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        String projectId = cases.get(0).getProjectId();
        // Validate once before submitting any case so callers receive a clear configuration error.
        executionDispatcher.assertExecutable(userId, projectId);

        log.info("[BatchExecution] Starting batch {} with {} cases, projectId={}", batchId, caseIds.size(), projectId);

        // 批次开始即预创建合并报告（BATCH），收尾时回填状态与合并地址
        com.smarttesting.platform.entity.Report batchReport = executionReportService.createBatchReport(
                projectId, batchId, userId, com.smarttesting.platform.util.ReportConstants.TRIGGER_MANUAL,
                environmentId, cases.isEmpty() ? null : cases.get(0).getNlp());

        // 逐个提交执行（平台节点链路下同批次的用例归入同一个作业，容器内串行）
        int submitted = 0;
        List<String> failedCases = new ArrayList<>();
        try {
            for (TestCase testCase : cases) {
                try {
                    caseExecutionService.execute(testCase.getId(), null, batchId, null, userId, null,
                            CaseExecutionService.ExecutionOptions.of(environmentId, null));
                    submitted++;
                } catch (Exception e) {
                    log.error("[BatchExecution] Failed to submit case {} to batch {}", testCase.getId(), batchId, e);
                    failedCases.add(testCase.getId());
                    // 提交失败也记一条失败记录，批次进度、合并报告与收尾统计把它计入失败
                    executionDispatcher.recordSubmitFailure(testCase.getId(), projectId, batchId, e.getMessage());
                }
            }
        } finally {
            // 全部用例提交完后封口，节点此后才能领取该批次的作业
            executionDispatcher.sealBatch(batchId);
        }

        // 所有用例提交均失败，直接报错并收敛批次报告
        if (submitted == 0) {
            executionReportService.completeReport(String.valueOf(batchReport.getId()), null,
                    com.smarttesting.platform.util.ReportConstants.STATUS_ERROR, null, null,
                    "所有用例提交执行均失败，共 " + failedCases.size() + " 个用例", null, java.time.LocalDateTime.now());
            throw new RuntimeException("所有用例提交执行均失败，共 " + failedCases.size() + " 个用例");
        }

        String message = "已提交 " + submitted + " 个用例执行";
        if (!failedCases.isEmpty()) {
            message += "，" + failedCases.size() + " 个提交失败";
        }

        // 批次完成检测与合并由 BatchFinalizationService 定时扫描完成（平台重启不丢）
        return new BatchExecuteResponse(
                batchId,
                submitted,
                message
        );
    }

    /**
     * 查询批次执行进度
     * 如果批次记录尚未创建（异步执行尚未启动），返回 PENDING 状态而不是 404
     */
    public BatchProgressResponse getBatchProgress(String batchId) {
        List<ExecutionRecord> records = executionRecordMapper.selectByBatchId(batchId);
        if (records.isEmpty()) {
            BatchProgressResponse pendingResponse = new BatchProgressResponse();
            pendingResponse.setBatchId(batchId);
            pendingResponse.setTotal(0);
            pendingResponse.setCompleted(0);
            pendingResponse.setSuccess(0);
            pendingResponse.setFailed(0);
            pendingResponse.setRunning(0);
            pendingResponse.setWaiting(0);
            pendingResponse.setStatus("PENDING");
            pendingResponse.setCases(new ArrayList<>());
            return pendingResponse;
        }

        BatchProgressResponse response = new BatchProgressResponse();
        response.setBatchId(batchId);
        response.setTotal(records.size());

        int completed = 0;
        int success = 0;
        int failed = 0;
        int running = 0;
        int waiting = 0;

        List<BatchProgressResponse.BatchCaseStatus> caseStatuses = new ArrayList<>();
        String projectId = null;
        String projectName = null;

        for (ExecutionRecord record : records) {
            TestCase testCase = testCaseMapper.selectById(record.getCaseId());

            BatchProgressResponse.BatchCaseStatus cs = new BatchProgressResponse.BatchCaseStatus();
            cs.setCaseId(record.getCaseId());
            cs.setCaseName(testCase != null ? testCase.getName() : "");
            cs.setExecutionId(record.getExecutionId());
            cs.setStatus(record.getStatus());
            caseStatuses.add(cs);

            if (testCase != null && projectId == null) {
                projectId = testCase.getProjectId();
                Project project = projectMapper.selectById(projectId);
                projectName = project != null ? project.getName() : "";
            }

            switch (record.getStatus()) {
                case "SUCCESS":
                    completed++;
                    success++;
                    break;
                case "FAILED":
                    completed++;
                    failed++;
                    break;
                case "PENDING":
                    // 平台节点链路排队中的用例：等待执行节点或等待同作业内的前序用例
                    waiting++;
                    break;
                case "RUNNING":
                default:
                    running++;
                    break;
            }
        }

        response.setProjectId(projectId);
        response.setProjectName(projectName);
        response.setCompleted(completed);
        response.setSuccess(success);
        response.setFailed(failed);
        response.setRunning(running);
        response.setWaiting(waiting);
        response.setCases(caseStatuses);
        response.setStatus(completed == records.size() ? "COMPLETED" : "RUNNING");

        // 查询合并报告URL
        Report batchReport = reportMapper.selectOne(
                new LambdaQueryWrapper<Report>()
                        .eq(Report::getBatchId, batchId)
                        .eq(Report::getType, "BATCH")
                        .last("LIMIT 1")
        );
        if (batchReport != null && batchReport.getMergedReportPath() != null) {
            response.setMergedReportUrl(batchReport.getResult());
        }

        return response;
    }

    /**
     * 批次全部完成时生成批次报告（幂等）。收尾逻辑在 {@link BatchFinalizationService}，两种执行方式共用。
     *
     * @param batchId  批次ID
     * @param planName 计划名称（兼容旧调用方，批次报告命名不再依赖它）
     */
    public void checkAndMergeBatch(String batchId, String planName) {
        batchFinalizationService.finalizeBatch(batchId);
    }

    /**
     * 无计划名称的重载（向后兼容）
     */
    public void checkAndMergeBatch(String batchId) {
        checkAndMergeBatch(batchId, null);
    }
}
