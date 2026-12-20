package com.smarttesting.platform.service;

import com.smarttesting.platform.entity.ExecutionJob;
import com.smarttesting.platform.entity.ExecutionRecord;
import com.smarttesting.platform.entity.Report;
import com.smarttesting.platform.mapper.ExecutionRecordMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 报告停止服务单测：节点作业取消 / 本地执行机转发 / 拒绝与终态保护 */
@ExtendWith(MockitoExtension.class)
class ReportCancelServiceTest {

    @Mock private ExecutionReportService executionReportService;
    @Mock private ReportStepService reportStepService;
    @Mock private ExecutionRecordMapper executionRecordMapper;
    @Mock private ExecutionJobStateService executionJobStateService;
    @Mock private ExecuteServiceGateway executeServiceGateway;

    @InjectMocks
    private ReportCancelService service;

    private static Report report(String status) {
        Report r = new Report();
        r.setId(10L);
        r.setStatus(status);
        r.setExecutionId("exec-10");
        return r;
    }

    private static ExecutionRecord record(String jobId, String url) {
        ExecutionRecord r = new ExecutionRecord();
        r.setExecutionId("exec-10");
        r.setJobId(jobId);
        r.setExecuteServiceUrl(url);
        return r;
    }

    @Test
    @DisplayName("平台节点：调用 ExecutionJobStateService.cancel，并收敛报告与当前步骤")
    void cancelPlatformJob() {
        when(executionReportService.findById(10L)).thenReturn(report("running"));
        when(executionRecordMapper.selectByExecutionId("exec-10")).thenReturn(record("job-1", null));
        ExecutionJob job = new ExecutionJob();
        job.setId("job-1");
        when(executionJobStateService.cancel("job-1")).thenReturn(job);

        service.cancel(10L);

        verify(executionJobStateService).cancel("job-1");
        verify(executionReportService).cancelReport(anyLong(), any());
        verify(reportStepService).markCurrentStepCancelled(10L, "用户已取消");
        verify(executeServiceGateway, never()).cancel(anyString(), anyString());
    }

    @Test
    @DisplayName("本地执行机：转发执行机取消失败（success=false）时不改报告状态并抛出提示")
    void localCancelFailure() {
        when(executionReportService.findById(10L)).thenReturn(report("running"));
        when(executionRecordMapper.selectByExecutionId("exec-10")).thenReturn(record(null, "http://localhost:3001"));
        when(executeServiceGateway.cancel("http://localhost:3001", "exec-10"))
                .thenReturn(Map.of("success", false, "message", "无法取消，任务可能已结束"));

        assertThatThrownBy(() -> service.cancel(10L))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("无法取消");
        verify(executionReportService, never()).cancelReport(anyLong(), any());
        verify(reportStepService, never()).markCurrentStepCancelled(anyLong(), anyString());
    }

    @Test
    @DisplayName("本地执行机：转发成功则收敛报告取消与当前步骤 error")
    void localCancelSuccess() {
        when(executionReportService.findById(10L)).thenReturn(report("running"));
        when(executionRecordMapper.selectByExecutionId("exec-10")).thenReturn(record(null, "http://localhost:3001"));
        when(executeServiceGateway.cancel("http://localhost:3001", "exec-10"))
                .thenReturn(Map.of("success", true, "message", "已发送取消信号"));

        service.cancel(10L);

        verify(executeServiceGateway).cancel("http://localhost:3001", "exec-10");
        verify(executionReportService).cancelReport(anyLong(), any());
        verify(reportStepService).markCurrentStepCancelled(10L, "用户已取消");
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
