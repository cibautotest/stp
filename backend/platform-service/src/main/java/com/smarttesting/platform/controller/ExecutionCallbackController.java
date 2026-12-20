package com.smarttesting.platform.controller;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smarttesting.platform.entity.Report;
import com.smarttesting.platform.entity.TestCase;
import com.smarttesting.platform.model.ExecutionCallbackRequest;
import com.smarttesting.platform.model.ExecutionStartedRequest;
import com.smarttesting.platform.service.ExecutionReportService;
import com.smarttesting.platform.service.TestCaseService;
import com.smarttesting.platform.util.ReportConstants;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.annotation.Resource;
import javax.validation.Valid;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Tag(name = "Execution Callback", description = "Execution engine callback APIs")
@RestController
@RequestMapping("/api/platform/callback")
public class ExecutionCallbackController {

    private static final Logger log = LoggerFactory.getLogger(ExecutionCallbackController.class);

    @Resource
    private TestCaseService testCaseService;

    @Resource
    private ExecutionReportService executionReportService;

    @Resource
    private com.smarttesting.platform.mapper.ExecutionRecordMapper executionRecordMapper;

    @Operation(summary = "Receive execution started callback")
    @PostMapping("/execution-started")
    public ResponseEntity<?> onExecutionStarted(@Valid @RequestBody ExecutionStartedRequest body) {
        try {
            String executionId = body.getExecutionId();
            log.info("Received execution started callback: caseId={}, executionId={}, reportId={}",
                    body.getCaseId(), executionId, body.getReportId());
            executionReportService.markRunning(body.getReportId(), executionId, LocalDateTime.now());
            if (executionId != null && !executionId.isBlank()) {
                executionRecordMapper.markRunningByExecutionId(executionId, LocalDateTime.now());
            }
            TestCase testCase = body.getCaseId() == null ? null : testCaseService.getById(body.getCaseId());
            if (testCase != null) {
                testCase.setStatus("RUNNING");
                testCase.setExecutedAt(LocalDateTime.now());
                testCaseService.updateById(testCase);
            }
            return ResponseEntity.ok(Map.of("success", true));
        } catch (Exception e) {
            log.error("Failed to process execution started callback", e);
            return ResponseEntity.internalServerError().body(Map.of("error", e.getMessage()));
        }
    }

    @Operation(summary = "Receive execution result callback")
    @PostMapping("/execution-result")
    public ResponseEntity<?> onExecutionResult(@Valid @RequestBody ExecutionCallbackRequest body) {
        try {
            String caseId = body.getCaseId();
            String executionId = body.getExecutionId() != null ? body.getExecutionId() : body.getTaskId();
            String status = body.getStatus();
            String error = body.getError();
            String reportUrl = body.getReportUrl() != null ? body.getReportUrl() : body.getReportPath();
            List<String> logs = body.getLogs() != null ? body.getLogs() : List.of();
            String reportStatus = ReportConstants.normalizeTerminalStatus(status);
            String ledgerStatus = ReportConstants.STATUS_SUCCESS.equals(reportStatus) ? "SUCCESS" : "FAILED";
            ObjectMapper objectMapper = new ObjectMapper();
            String logsJson = null;
            try {
                logsJson = objectMapper.writeValueAsString(logs);
            } catch (JsonProcessingException e) {
                log.warn("Failed to serialize logs", e);
            }

            log.info("Received execution callback: caseId={}, executionId={}, reportId={}, status={}",
                    caseId, executionId, body.getReportId(), status);

            TestCase testCase = testCaseService.getById(caseId);
            if (testCase != null) {
                testCase.setStatus(ledgerStatus);
                testCase.setExecutedAt(LocalDateTime.now());
                testCase.setReportGeneratedAt(LocalDateTime.now());
                if (reportUrl != null) {
                    testCase.setHtmlReportPath(reportUrl);
                    testCase.setFullReportPath(reportUrl);
                }
                testCaseService.updateById(testCase);
            }

            // 优先按预创建报告（reportId / executionId）原位收敛；调试执行不落报告
            Report existing = executionReportService.completeReport(body.getReportId(), executionId,
                    reportStatus, body.getDuration(), reportUrl, error, logsJson, LocalDateTime.now());
            if (existing == null && caseId != null && !caseId.startsWith("debug-")) {
                // 历史/未预创建路径兜底：按 executionId 幂等补写报告
                Report report = new Report();
                report.setCaseId(caseId);
                report.setType(ReportConstants.TYPE_SINGLE);
                report.setStatus(reportStatus);
                report.setName(ReportConstants.caseReportName(testCase != null ? testCase.getName() : caseId, LocalDateTime.now()));
                report.setProjectId(testCase != null ? testCase.getProjectId() : null);
                report.setDirectoryId(testCase != null ? testCase.getDirectoryId() : null);
                report.setError(error);
                report.setNlp(testCase != null ? testCase.getNlp() : null);
                report.setUrl(testCase != null ? testCase.getUrl() : null);
                report.setYamlFlow(testCase != null ? testCase.getYamlFlow() : null);
                report.setDuration(body.getDuration());
                report.setResult(reportUrl);
                report.setLogs(logsJson);
                report.setFinishedAt(LocalDateTime.now());
                report.setCreatedAt(LocalDateTime.now());
                executionReportService.upsertSingleReport(report, executionId);
            }

            // 回调落账：把执行账本置为终态并记录耗时；账本已是终态时不回退（前端到终态后会再回调一次）
            executionRecordMapper.finishByExecutionId(executionId, ledgerStatus, body.getDuration(), LocalDateTime.now());

            log.info("Execution result saved: caseId={}, status={}, reportStatus={}", caseId, status, reportStatus);
            return ResponseEntity.ok(Map.of("success", true));
        } catch (Exception e) {
            log.error("Failed to process execution callback", e);
            return ResponseEntity.internalServerError().body(Map.of("error", e.getMessage()));
        }
    }
}
