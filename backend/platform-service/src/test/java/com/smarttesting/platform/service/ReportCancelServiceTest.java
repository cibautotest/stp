package com.smarttesting.platform.service;

import com.smarttesting.platform.entity.ExecutionJob;
import com.smarttesting.platform.entity.ExecutionRecord;
import com.smarttesting.platform.entity.Report;
import com.smarttesting.platform.entity.TestCase;
import com.smarttesting.platform.mapper.ExecutionRecordMapper;
import com.smarttesting.platform.mapper.TestCaseMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.client.ResourceAccessException;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 报告停止服务单测：节点作业取消 / 本地执行机转发 / 通知失败仍收敛状态 / 终态保护 */
@ExtendWith(MockitoExtension.class)
class ReportCancelServiceTest {

    @Mock private ExecutionReportService executionReportService;
    @Mock private ReportStepService reportStepService;
    @Mock private ExecutionRecordMapper executionRecordMapper;
    @Mock private TestCaseMapper testCaseMapper;
    @Mock private ExecutionJobStateService executionJobStateService;
    @Mock private ExecuteServiceGateway executeServiceGateway;

    @InjectMocks
    private ReportCancelService service;

    private static Report report(String status) {
        Report r = new Report();
        r.setId(10L);
        r.setStatus(status);
        r.setExecutionId("exec-10");
        r.setCaseId("case-10");
        return r;
    }

    private static ExecutionRecord record(String jobId, String url) {
        ExecutionRecord r = new ExecutionRecord();
        r.setExecutionId("exec-10");
        r.setCaseId("case-10");
        r.setJobId(jobId);
        r.setExecuteServiceUrl(url);
        return r;
    }

    private static TestCase testCase() {
        TestCase tc = new TestCase();
        tc.setId("case-10");
        tc.setStatus("RUNNING");
        return tc;
    }

    @Test
    @DisplayName("平台节点：调用 ExecutionJobStateService.cancel，并收敛报告、当前步骤、执行记录与用例")
    void cancelPlatformJob() {
        when(executionReportService.findById(10L)).thenReturn(report("running"));
        when(executionRecordMapper.selectByExecutionId("exec-10")).thenReturn(record("job-1", null));
        ExecutionJob job = new ExecutionJob();
        job.setId("job-1");
        when(executionJobStateService.cancel("job-1")).thenReturn(job);
        TestCase tc = testCase();
        when(testCaseMapper.selectById("case-10")).thenReturn(tc);

        String warning = service.cancel(10L);

        assertThat(warning).isNull();
        verify(executionJobStateService).cancel("job-1");
        verify(executionReportService).cancelReport(anyLong(), any());
        verify(reportStepService).markCurrentStepCancelled(10L, "用户已取消");
        verify(executionRecordMapper).finishByExecutionId(eq("exec-10"), eq("FAILED"), isNull(), any());
        assertThat(tc.getStatus()).isEqualTo("FAILED");
        verify(testCaseMapper).updateById(tc);
        verify(executeServiceGateway, never()).cancel(anyString(), anyString());
    }

    @Test
    @DisplayName("本地执行机返回已结束/无法取消：不抛错不提示错误，仍收敛报告/记录/用例")
    void localCancelRejectedStillConverges() {
        when(executionReportService.findById(10L)).thenReturn(report("running"));
        when(executionRecordMapper.selectByExecutionId("exec-10")).thenReturn(record(null, "http://localhost:3001"));
        when(executeServiceGateway.cancel("http://localhost:3001", "exec-10"))
                .thenReturn(Map.of("success", false, "message", "执行已结束"));
        TestCase tc = testCase();
        when(testCaseMapper.selectById("case-10")).thenReturn(tc);

        String warning = service.cancel(10L);

        assertThat(warning).isNull();
        verify(executionReportService).cancelReport(anyLong(), any());
        verify(reportStepService).markCurrentStepCancelled(10L, "用户已取消");
        verify(executionRecordMapper).finishByExecutionId(eq("exec-10"), eq("FAILED"), isNull(), any());
        assertThat(tc.getStatus()).isEqualTo("FAILED");
        verify(testCaseMapper).updateById(tc);
    }

    @Test
    @DisplayName("本地执行机不可达：不抛错，仍收敛状态并返回提示")
    void localEngineUnreachableStillConverges() {
        when(executionReportService.findById(10L)).thenReturn(report("running"));
        when(executionRecordMapper.selectByExecutionId("exec-10")).thenReturn(record(null, "http://localhost:3001"));
        when(executeServiceGateway.cancel("http://localhost:3001", "exec-10"))
                .thenThrow(new ResourceAccessException("Connection refused"));

        assertThatCode(() -> {
            String warning = service.cancel(10L);
            assertThat(warning).contains("不可达");
        }).doesNotThrowAnyException();

        verify(executionReportService).cancelReport(anyLong(), any());
        verify(reportStepService).markCurrentStepCancelled(10L, "用户已取消");
        verify(executionRecordMapper).finishByExecutionId(eq("exec-10"), eq("FAILED"), isNull(), any());
    }

    @Test
    @DisplayName("执行记录缺失：不抛错，仍收敛报告与用例状态")
    void missingRecordStillConverges() {
        when(executionReportService.findById(10L)).thenReturn(report("running"));
        when(executionRecordMapper.selectByExecutionId("exec-10")).thenReturn(null);
        TestCase tc = testCase();
        when(testCaseMapper.selectById("case-10")).thenReturn(tc);

        String warning = service.cancel(10L);

        assertThat(warning).contains("未找到执行任务");
        verify(executionReportService).cancelReport(anyLong(), any());
        verify(reportStepService).markCurrentStepCancelled(10L, "用户已取消");
        verify(executionRecordMapper).finishByExecutionId(eq("exec-10"), eq("FAILED"), isNull(), any());
        assertThat(tc.getStatus()).isEqualTo("FAILED");
        verify(testCaseMapper).updateById(tc);
    }

    @Test
    @DisplayName("本地执行机：转发成功则收敛报告取消与当前步骤 error")
    void localCancelSuccess() {
        when(executionReportService.findById(10L)).thenReturn(report("running"));
        when(executionRecordMapper.selectByExecutionId("exec-10")).thenReturn(record(null, "http://localhost:3001"));
        when(executeServiceGateway.cancel("http://localhost:3001", "exec-10"))
                .thenReturn(Map.of("success", true, "message", "已发送取消信号"));

        String warning = service.cancel(10L);

        assertThat(warning).isNull();
        verify(executeServiceGateway).cancel("http://localhost:3001", "exec-10");
        verify(executionReportService).cancelReport(anyLong(), any());
        verify(reportStepService).markCurrentStepCancelled(10L, "用户已取消");
        verify(executionRecordMapper).finishByExecutionId(eq("exec-10"), eq("FAILED"), isNull(), any());
    }

    @Test
    @DisplayName("终态报告不可停止")
    void terminalReportRejected() {
        when(executionReportService.findById(10L)).thenReturn(report("success"));
        assertThatThrownBy(() -> service.cancel(10L))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("报告已结束");
        verify(executionRecordMapper, never()).selectByExecutionId(anyString());
    }
}
