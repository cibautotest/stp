package com.smarttesting.platform.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smarttesting.platform.entity.ExecutionRecord;
import com.smarttesting.platform.entity.Report;
import com.smarttesting.platform.entity.TestCase;
import com.smarttesting.platform.mapper.ExecutionRecordMapper;
import com.smarttesting.platform.mapper.TestCaseMapper;
import com.smarttesting.platform.model.ExecuteStatusResponse;
import com.smarttesting.platform.util.ReportConstants;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.HttpClientErrorException;

import javax.annotation.Resource;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 执行状态同步服务
 * 定时任务轮询本地执行机状态，兜底收敛执行记录、用例与预创建报告。
 */
@Service
public class ExecutionStatusSyncService {

    private static final Logger log = LoggerFactory.getLogger(ExecutionStatusSyncService.class);

    @Resource
    private ExecutionRecordMapper executionRecordMapper;

    @Resource
    private TestCaseMapper testCaseMapper;

    @Resource
    private ExecutionReportService executionReportService;

    @Resource
    private ExecuteServiceGateway executeServiceGateway;

    @Resource
    private ObjectMapper objectMapper;

    /**
     * 每 10 秒轮询一次 RUNNING 状态的执行记录
     */
    @Scheduled(fixedRate = 10000)
    @Transactional
    public void syncExecutionStatuses() {
        List<ExecutionRecord> runningRecords = executionRecordMapper.selectRunningRecords();

        if (runningRecords.isEmpty()) {
            return;
        }

        log.info("[ExecutionStatusSync] Polling {} running execution records", runningRecords.size());

        for (ExecutionRecord record : runningRecords) {
            try {
                syncSingleExecution(record);
            } catch (Exception e) {
                log.error("[ExecutionStatusSync] Failed to sync executionId: {}", record.getExecutionId(), e);
            }
        }
    }

    private void syncSingleExecution(ExecutionRecord record) {
        String executionId = record.getExecutionId();

        ExecuteStatusResponse statusResponse;
        try {
            statusResponse = executeServiceGateway.getStatus(record.getExecuteServiceUrl(), executionId);
        } catch (HttpClientErrorException e) {
            // 执行机的执行记录是内存态：执行引擎重新部署/重启后，历史 executionId 必然查不到（404）。
            // 此时必须把本地记录收敛掉，否则每 10 秒重复报错、用例永久停留在 RUNNING。
            if (e.getStatusCode().is4xxClientError()) {
                recoverLostExecution(record, e);
                return;
            }
            throw e;
        }
        String remoteStatus = statusResponse.getStatus();
        log.debug("[ExecutionStatusSync] executionId={}, remoteStatus={}", executionId, remoteStatus);

        String reportStatus = ReportConstants.mapRemoteStatus(remoteStatus);

        if (ReportConstants.isTerminal(reportStatus)) {
            updateExecutionCompleted(record, statusResponse, reportStatus);
        } else if (ReportConstants.STATUS_RUNNING.equals(reportStatus)) {
            if (!"RUNNING".equals(record.getStatus())) {
                record.setStatus("RUNNING");
                executionRecordMapper.updateById(record);
            }
            executionReportService.markRunningByExecutionId(executionId, LocalDateTime.now());
        }
    }

    /**
     * 执行机已不存在该 executionId（典型场景：执行引擎重新部署，内存态执行记录丢失）：
     * 把本地执行记录与用例收敛为 FAILED，预创建报告收敛为 error，
     * 避免定时任务每 10 秒重复报错、用例永久停留在 RUNNING。
     */
    private void recoverLostExecution(ExecutionRecord record, HttpClientErrorException cause) {
        String executionId = record.getExecutionId();
        String reason = "执行机已重启或任务已过期，执行记录丢失（executionId=" + executionId + "）";
        log.warn("[ExecutionStatusSync] Execution lost on engine, marking FAILED: executionId={}, httpStatus={}, body={}",
                executionId, cause.getRawStatusCode(), cause.getResponseBodyAsString());

        record.setStatus("FAILED");
        executionRecordMapper.updateById(record);

        TestCase testCase = testCaseMapper.selectById(record.getCaseId());
        if (testCase != null) {
            testCase.setStatus("FAILED");
            testCase.setExecutedAt(LocalDateTime.now());
            testCaseMapper.updateById(testCase);
        }

        Report existing = executionReportService.completeByExecutionId(executionId, ReportConstants.STATUS_ERROR,
                record.getDuration(), null, reason, LocalDateTime.now());
        if (existing == null) {
            Report report = buildFallbackReport(record, testCase, ReportConstants.STATUS_ERROR, reason);
            executionReportService.upsertSingleReport(report, executionId);
        }
    }

    private void updateExecutionCompleted(ExecutionRecord record, ExecuteStatusResponse response, String reportStatus) {
        String caseId = record.getCaseId();
        String ledgerStatus = ReportConstants.STATUS_SUCCESS.equals(reportStatus) ? "SUCCESS" : "FAILED";

        // 1. 更新 ExecutionRecord 状态（含执行耗时）
        record.setStatus(ledgerStatus);
        if (response.getDuration() != null) {
            record.setDuration(response.getDuration());
        }
        executionRecordMapper.updateById(record);

        // 2. 查询并更新 TestCase 状态
        TestCase testCase = testCaseMapper.selectById(caseId);
        if (testCase != null) {
            testCase.setStatus(ledgerStatus);
            testCase.setExecutedAt(LocalDateTime.now());
            if (response.getReportUrl() != null && !response.getReportUrl().isBlank()) {
                testCase.setHtmlReportPath(response.getReportUrl());
                testCase.setReportGeneratedAt(LocalDateTime.now());
            }
            testCaseMapper.updateById(testCase);
        }

        // 3. 收敛预创建报告（所有类型统一处理）
        Report existing = executionReportService.completeByExecutionId(record.getExecutionId(), reportStatus,
                response.getDuration(), response.getReportUrl(), response.getError(), LocalDateTime.now());
        if (existing == null) {
            Report report = buildFallbackReport(record, testCase, reportStatus, response.getError());
            report.setDuration(response.getDuration());
            report.setResult(response.getReportUrl());
            executionReportService.upsertSingleReport(report, record.getExecutionId());
        }
        log.info("[ExecutionStatusSync] Execution completed: caseId={}, reportStatus={}", caseId, reportStatus);
    }

    private Report buildFallbackReport(ExecutionRecord record, TestCase testCase, String reportStatus, String error) {
        Report report = new Report();
        report.setCaseId(record.getCaseId());
        report.setBatchId(record.getBatchId());
        report.setType(ReportConstants.TYPE_SINGLE);
        report.setStatus(reportStatus);
        report.setDuration(record.getDuration());
        report.setName(ReportConstants.caseReportName(testCase != null ? testCase.getName() : record.getCaseId(), LocalDateTime.now()));
        report.setError(error);
        if (testCase != null) {
            report.setProjectId(testCase.getProjectId());
            report.setDirectoryId(testCase.getDirectoryId());
            report.setNlp(testCase.getNlp());
            report.setUrl(testCase.getUrl());
            report.setYamlFlow(testCase.getYamlFlow());
        }
        report.setEnvironmentId(record.getEnvironmentId());
        report.setCreatedAt(LocalDateTime.now());
        report.setFinishedAt(LocalDateTime.now());
        return report;
    }
}
