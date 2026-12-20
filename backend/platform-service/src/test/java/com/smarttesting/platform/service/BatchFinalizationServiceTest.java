package com.smarttesting.platform.service;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.smarttesting.platform.entity.ExecutionJob;
import com.smarttesting.platform.entity.ExecutionRecord;
import com.smarttesting.platform.entity.Report;
import com.smarttesting.platform.entity.TestCase;
import com.smarttesting.platform.mapper.ApiExchangeMapper;
import com.smarttesting.platform.mapper.ExecutionRecordMapper;
import com.smarttesting.platform.mapper.ReportMapper;
import com.smarttesting.platform.mapper.TestCaseMapper;
import com.smarttesting.platform.model.MergeReportRequest;
import com.smarttesting.platform.model.MergeReportResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 批次收尾单测（design D10）：可收尾 / 有未完成 / 作业未终结 / 重复触发；平台链路不请求节点，本地链路请求合并。
 */
@ExtendWith(MockitoExtension.class)
class BatchFinalizationServiceTest {

    @Mock private ExecutionRecordMapper executionRecordMapper;
    @Mock private ReportMapper reportMapper;
    @Mock private TestCaseMapper testCaseMapper;
    @Mock private ApiExchangeMapper apiExchangeMapper;
    @Mock private JobQueueService jobQueueService;
    @Mock private ExecuteServiceGateway executeServiceGateway;
    @Mock private PlanExecutionService planExecutionService;
    @Mock private PlanReportService planReportService;

    @InjectMocks
    private BatchFinalizationService service;

    @TempDir
    Path storage;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "storageDirectory", storage.toString());
    }

    private static ExecutionRecord record(String status, String jobId) {
        ExecutionRecord r = new ExecutionRecord();
        r.setCaseId("case-1");
        r.setBatchId("b1");
        r.setExecutionId("exec-1");
        r.setStatus(status);
        r.setJobId(jobId);
        r.setDuration(1000L);
        r.setExecuteServiceUrl("http://localhost:3001");
        return r;
    }

    private void records(ExecutionRecord... records) {
        when(executionRecordMapper.selectByBatchId("b1")).thenReturn(List.of(records));
    }

    @Test
    @DisplayName("U8-有未完成 仍有排队 / 运行中的记录：不收尾")
    void notFinalizableWhileRunning() {
        records(record("PENDING", "j1"), record("SUCCESS", "j1"));

        assertThat(service.finalizeBatch("b1")).isFalse();
        verify(reportMapper, never()).insert(any(Report.class));
    }

    @Test
    @DisplayName("U8-作业未终结 平台链路记录已终态但作业仍在运行：不收尾")
    void notFinalizableWhileJobActive() {
        records(record("SUCCESS", "j1"));
        ExecutionJob job = new ExecutionJob();
        job.setEngineVersion("registry/stp/execute:1.0.0");
        job.setStatus(ExecutionJob.STATUS_RUNNING);
        when(jobQueueService.findBatchJob("b1")).thenReturn(job);

        assertThat(service.finalizeBatch("b1")).isFalse();
        verify(reportMapper, never()).insert(any(Report.class));
    }

    @Test
    @DisplayName("U8-可收尾（平台链路） 计划批次：合并报告地址回写计划报告，不往 reports 插 BATCH 记录")
    void finalizesPlatformBatch() throws Exception {
        records(record("SUCCESS", "j1"), record("FAILED", "j1"));
        ExecutionJob job = new ExecutionJob();
        job.setEngineVersion("registry/stp/execute:1.0.0");
        job.setStatus(ExecutionJob.STATUS_SUCCESS);
        job.setPlanId("plan-1");
        job.setExpectedTotal(2);
        when(jobQueueService.findBatchJob("b1")).thenReturn(job);
        com.smarttesting.platform.entity.PlanReport planReport = new com.smarttesting.platform.entity.PlanReport();
        planReport.setId(99L);
        planReport.setBatchId("b1");
        planReport.setStatus("running");
        when(planReportService.findByBatchId("b1")).thenReturn(planReport);
        Files.writeString(storage.resolve("batch-b1.html"), "<html></html>");

        assertThat(service.finalizeBatch("b1")).isTrue();

        verify(reportMapper, never()).insert(any(Report.class));
        verify(planReportService).attachMergedReport("b1", "batch-b1", "/api/platform/reports/content/batch-b1");
        verify(executeServiceGateway, never()).mergeReports(anyString(), any());
        verify(planExecutionService).updatePlanExecutionResult("plan-1", "b1", 1, 2);
    }

    @Test
    @DisplayName("平台链路合并报告未上传：批次报告不带合并地址")
    void platformBatchWithoutMergedFile() {
        records(record("SUCCESS", "j1"));
        ExecutionJob job = new ExecutionJob();
        job.setEngineVersion("registry/stp/execute:1.0.0");
        job.setStatus(ExecutionJob.STATUS_SUCCESS);
        when(jobQueueService.findBatchJob("b1")).thenReturn(job);
        when(reportMapper.selectOne(any(Wrapper.class))).thenReturn(null);

        assertThat(service.finalizeBatch("b1")).isTrue();
        ArgumentCaptor<Report> report = ArgumentCaptor.forClass(Report.class);
        verify(reportMapper).insert(report.capture());
        assertThat(report.getValue().getMergedReportPath()).isNull();
        assertThat(report.getValue().getResult()).isNull();
    }

    @Test
    @DisplayName("本地链路：请求执行机合并，成功后写入合并地址")
    void localBatchRequestsMerge() {
        records(record("SUCCESS", null), record("FAILED", null));
        when(reportMapper.selectOne(any(Wrapper.class))).thenReturn(null);
        when(jobQueueService.findBatchJob("b1")).thenReturn(null);
        when(executeServiceGateway.mergeReports(eq("http://localhost:3001"), any(MergeReportRequest.class)))
                .thenReturn(new MergeReportResponse(true, "merged-1", "/api/platform/reports/content/merged-1", null));

        assertThat(service.finalizeBatch("b1")).isTrue();

        ArgumentCaptor<Report> report = ArgumentCaptor.forClass(Report.class);
        verify(reportMapper).insert(report.capture());
        assertThat(report.getValue().getResult()).isEqualTo("/api/platform/reports/content/merged-1");
        verify(planExecutionService, never()).updatePlanExecutionResult(anyString(), anyString(), org.mockito.ArgumentMatchers.anyInt(), org.mockito.ArgumentMatchers.anyInt());
    }

    @Test
    @DisplayName("U8-重复触发 已有批次报告：不收尾；并发插入撞唯一索引时也只生效一次")
    void idempotent() {
        records(record("SUCCESS", null));
        Report existing = new Report();
        existing.setId(9L);
        existing.setType("BATCH");
        when(reportMapper.selectOne(any(Wrapper.class))).thenReturn(existing);
        assertThat(service.finalizeBatch("b1")).isFalse();

        when(reportMapper.selectOne(any(Wrapper.class))).thenReturn(null);
        when(reportMapper.insert(any(Report.class))).thenThrow(new DuplicateKeyException("uk_reports_batch_type"));
        assertThat(service.finalizeBatch("b1")).isFalse();
        verify(apiExchangeMapper, never()).updateReportIdByExecutionId(anyString(), org.mockito.ArgumentMatchers.anyLong());
    }
}
