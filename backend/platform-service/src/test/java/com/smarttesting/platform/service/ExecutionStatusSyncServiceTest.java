package com.smarttesting.platform.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smarttesting.platform.entity.ExecutionRecord;
import com.smarttesting.platform.entity.Report;
import com.smarttesting.platform.entity.TestCase;
import com.smarttesting.platform.mapper.ExecutionRecordMapper;
import com.smarttesting.platform.mapper.TestCaseMapper;
import com.smarttesting.platform.model.ExecuteStatusResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * ExecutionStatusSyncService 单测
 * 覆盖点：执行机重启后内存态执行记录丢失（状态查询 404）时，
 * 平台必须把本地执行记录/用例收敛为 FAILED，而不是每 10 秒重复报错；
 * 执行机 5xx 属于可重试故障，不得改动本地状态。
 */
@ExtendWith(MockitoExtension.class)
class ExecutionStatusSyncServiceTest {

    private static final String ENGINE_URL = "http://localhost:3001";

    @InjectMocks
    private ExecutionStatusSyncService service;

    @Mock
    private ExecutionRecordMapper executionRecordMapper;

    @Mock
    private TestCaseMapper testCaseMapper;

    @Mock
    private ExecutionReportService executionReportService;

    @Mock
    private ExecuteServiceGateway executeServiceGateway;

    @Mock
    private ObjectMapper objectMapper;

    private ExecutionRecord runningRecord() {
        ExecutionRecord record = new ExecutionRecord();
        record.setExecutionId("exec-404");
        record.setCaseId("case-1");
        record.setStatus("RUNNING");
        record.setExecuteServiceUrl(ENGINE_URL);
        return record;
    }

    @Test
    @DisplayName("执行机返回 404（记录已丢失）→ 执行记录与用例收敛为 FAILED 并落失败报告")
    void marksExecutionFailedWhenEngineLosesRecord() {
        ExecutionRecord record = runningRecord();
        when(executionRecordMapper.selectRunningRecords()).thenReturn(List.of(record));
        when(executeServiceGateway.getStatus(ENGINE_URL, "exec-404")).thenThrow(HttpClientErrorException.create(
                HttpStatus.NOT_FOUND, "Not Found", HttpHeaders.EMPTY,
                "{\"error\":\"NOT_FOUND\",\"message\":\"执行记录不存在: exec-404\"}".getBytes(StandardCharsets.UTF_8),
                StandardCharsets.UTF_8));

        TestCase testCase = new TestCase();
        testCase.setId("case-1");
        testCase.setName("用例1");
        testCase.setStatus("RUNNING");
        when(testCaseMapper.selectById("case-1")).thenReturn(testCase);

        assertThatCode(() -> service.syncExecutionStatuses()).doesNotThrowAnyException();

        ArgumentCaptor<ExecutionRecord> recordCaptor = ArgumentCaptor.forClass(ExecutionRecord.class);
        verify(executionRecordMapper).updateById(recordCaptor.capture());
        assertThat(recordCaptor.getValue().getStatus()).isEqualTo("FAILED");

        ArgumentCaptor<TestCase> caseCaptor = ArgumentCaptor.forClass(TestCase.class);
        verify(testCaseMapper).updateById(caseCaptor.capture());
        assertThat(caseCaptor.getValue().getStatus()).isEqualTo("FAILED");

        ArgumentCaptor<Report> reportCaptor = ArgumentCaptor.forClass(Report.class);
        verify(executionReportService).upsertSingleReport(reportCaptor.capture(), eq("exec-404"));
        assertThat(reportCaptor.getValue().getStatus()).isEqualTo("error");
        assertThat(reportCaptor.getValue().getError()).contains("执行记录丢失");
    }

    @Test
    @DisplayName("执行机 5xx 属可重试故障 → 不改动本地状态，仅记录错误")
    void keepsRecordWhenEngineFailsWith5xx() {
        ExecutionRecord record = runningRecord();
        when(executionRecordMapper.selectRunningRecords()).thenReturn(List.of(record));
        when(executeServiceGateway.getStatus(anyString(), anyString())).thenThrow(HttpServerErrorException.create(
                HttpStatus.INTERNAL_SERVER_ERROR, "Internal Server Error", HttpHeaders.EMPTY,
                "boom".getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8));

        assertThatCode(() -> service.syncExecutionStatuses()).doesNotThrowAnyException();

        verify(executionRecordMapper, never()).updateById(org.mockito.ArgumentMatchers.any(ExecutionRecord.class));
        verifyNoInteractions(executionReportService);
    }

    @Test
    @DisplayName("执行机返回 queued（串行排队中）→ 不把待执行报告误置为执行中")
    void queuedTaskDoesNotMarkReportRunning() {
        ExecutionRecord record = runningRecord();
        when(executionRecordMapper.selectRunningRecords()).thenReturn(List.of(record));
        ExecuteStatusResponse status = new ExecuteStatusResponse();
        status.setStatus("queued");
        when(executeServiceGateway.getStatus(ENGINE_URL, "exec-404")).thenReturn(status);

        assertThatCode(() -> service.syncExecutionStatuses()).doesNotThrowAnyException();

        verify(executionRecordMapper, never()).updateById(org.mockito.ArgumentMatchers.any(ExecutionRecord.class));
        verifyNoInteractions(executionReportService);
    }

    @Test
    @DisplayName("执行机返回 running → 兜底回填报告执行中")
    void runningTaskMarksReportRunning() {
        ExecutionRecord record = runningRecord();
        when(executionRecordMapper.selectRunningRecords()).thenReturn(List.of(record));
        ExecuteStatusResponse status = new ExecuteStatusResponse();
        status.setStatus("running");
        when(executeServiceGateway.getStatus(ENGINE_URL, "exec-404")).thenReturn(status);

        service.syncExecutionStatuses();

        verify(executionReportService).markRunningByExecutionId(org.mockito.ArgumentMatchers.eq("exec-404"),
                org.mockito.ArgumentMatchers.any(java.time.LocalDateTime.class));
    }
}
