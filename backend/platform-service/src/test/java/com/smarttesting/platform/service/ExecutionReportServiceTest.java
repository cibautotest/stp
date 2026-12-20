package com.smarttesting.platform.service;

import com.smarttesting.platform.entity.Report;
import com.smarttesting.platform.entity.TestCase;
import com.smarttesting.platform.mapper.ApiExchangeMapper;
import com.smarttesting.platform.mapper.ReportMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 报告生命周期单测：预创建、started 流转、终态幂等与取消态保护 */
@ExtendWith(MockitoExtension.class)
class ExecutionReportServiceTest {

    @Mock private ReportMapper reportMapper;
    @Mock private ApiExchangeMapper apiExchangeMapper;

    @InjectMocks
    private ExecutionReportService service;

    private static Report report(Long id, String status) {
        Report r = new Report();
        r.setId(id);
        r.setCaseId("case-1");
        r.setStatus(status);
        r.setCreatedAt(LocalDateTime.now());
        return r;
    }

    @Test
    @DisplayName("预创建用例报告：名称按规则生成，状态/执行人/环境/计划报告快照落库")
    void createCaseReport() {
        TestCase tc = new TestCase();
        tc.setId("case-1");
        tc.setName("登录验证");
        tc.setProjectId("p1");
        tc.setDirectoryId("d1");
        tc.setNlp("打开页面");
        tc.setUrl("http://example.com");

        Report created = service.createCaseReport(tc, 7L, "manual", "env-1", 99L, "batch-1", "pending", "{\"executionMode\":\"NLP\"}");

        assertThat(created.getStatus()).isEqualTo("pending");
        assertThat(created.getName()).startsWith("登录验证-").contains(":");
        ArgumentCaptor<Report> captor = ArgumentCaptor.forClass(Report.class);
        verify(reportMapper).insert(captor.capture());
        Report saved = captor.getValue();
        assertThat(saved.getType()).isEqualTo("SINGLE");
        assertThat(saved.getUserId()).isEqualTo(7L);
        assertThat(saved.getTriggerType()).isEqualTo("manual");
        assertThat(saved.getEnvironmentId()).isEqualTo("env-1");
        assertThat(saved.getPlanReportId()).isEqualTo(99L);
        assertThat(saved.getBatchId()).isEqualTo("batch-1");
        assertThat(saved.getExecutionConfig()).isEqualTo("{\"executionMode\":\"NLP\"}");
    }

    @Test
    @DisplayName("started 回调：未终态报告置 running 并回填开始时间；已终态不回退")
    void markRunning() {
        when(reportMapper.selectById(1L)).thenReturn(report(1L, "pending"));
        assertThat(service.markRunning("1", "exec-1", LocalDateTime.now())).isTrue();
        ArgumentCaptor<Report> captor = ArgumentCaptor.forClass(Report.class);
        verify(reportMapper).updateById(captor.capture());
        assertThat(captor.getValue().getStatus()).isEqualTo("running");
        assertThat(captor.getValue().getStartedAt()).isNotNull();

        when(reportMapper.selectById(2L)).thenReturn(report(2L, "success"));
        assertThat(service.markRunning("2", "exec-2", LocalDateTime.now())).isFalse();
        verify(reportMapper, never()).updateById(org.mockito.ArgumentMatchers.argThat(r -> Long.valueOf(2L).equals(r.getId())));
    }

    @Test
    @DisplayName("终态写入：未终态报告写入状态/耗时/结束时间；重复回调不覆盖首次结果")
    void completeReport() {
        LocalDateTime now = LocalDateTime.now();
        Report pending = report(3L, "running");
        when(reportMapper.selectById(3L)).thenReturn(pending);
        service.completeReport("3", "exec-3", "COMPLETED", 1234L, "/r/1", null, null, now);

        ArgumentCaptor<Report> captor = ArgumentCaptor.forClass(Report.class);
        verify(reportMapper).updateById(captor.capture());
        assertThat(captor.getValue().getStatus()).isEqualTo("success");
        assertThat(captor.getValue().getDuration()).isEqualTo(1234L);
        assertThat(captor.getValue().getFinishedAt()).isEqualTo(now);

        Report done = report(4L, "error");
        done.setError("first error");
        done.setResult("/r/old");
        done.setLogs("[]");
        done.setDuration(10L);
        when(reportMapper.selectById(4L)).thenReturn(done);
        service.completeReport("4", "exec-4", "COMPLETED", 99L, "/r/2", "second", null, now);
        verify(reportMapper, never()).updateById(org.mockito.ArgumentMatchers.argThat(r -> Long.valueOf(4L).equals(r.getId())));
    }

    @Test
    @DisplayName("取消态报告收到后续回调：只补结果/错误信息，不改变 cancel 状态")
    void cancelReportIsNotOverwritten() {
        Report cancelled = report(5L, "cancel");
        when(reportMapper.selectById(5L)).thenReturn(cancelled);
        when(reportMapper.selectById(5L)).thenReturn(cancelled, cancelled);
        service.completeReport("5", "exec-5", "COMPLETED", 500L, "/r/3", "late error", null, LocalDateTime.now());

        ArgumentCaptor<Report> captor = ArgumentCaptor.forClass(Report.class);
        verify(reportMapper).updateById(captor.capture());
        Report patch = captor.getValue();
        assertThat(patch.getStatus()).isNull();
        assertThat(patch.getResult()).isEqualTo("/r/3");
        assertThat(patch.getError()).isEqualTo("late error");
    }

    @Test
    @DisplayName("取消报告：仅未终态可取消")
    void cancelReport() {
        when(reportMapper.selectById(6L)).thenReturn(report(6L, "running"));
        assertThat(service.cancelReport(6L, LocalDateTime.now())).isTrue();
        ArgumentCaptor<Report> captor = ArgumentCaptor.forClass(Report.class);
        verify(reportMapper).updateById(captor.capture());
        assertThat(captor.getValue().getStatus()).isEqualTo("cancel");
        assertThat(captor.getValue().getFinishedAt()).isNotNull();

        when(reportMapper.selectById(7L)).thenReturn(report(7L, "success"));
        assertThat(service.cancelReport(7L, LocalDateTime.now())).isFalse();
        verify(reportMapper, never()).updateById(org.mockito.ArgumentMatchers.argThat(r -> Long.valueOf(7L).equals(r.getId())));
    }
}
