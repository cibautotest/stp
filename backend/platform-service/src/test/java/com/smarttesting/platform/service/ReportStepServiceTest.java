package com.smarttesting.platform.service;

import com.smarttesting.platform.entity.Report;
import com.smarttesting.platform.entity.ReportStep;
import com.smarttesting.platform.mapper.ReportMapper;
import com.smarttesting.platform.mapper.ReportStepMapper;
import com.smarttesting.platform.model.ReportStepFinishRequest;
import com.smarttesting.platform.model.ReportStepPlanRequest;
import com.smarttesting.platform.model.ReportStepsResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 执行记录步骤服务单测：running 推导、截图落盘、取消标记与终态忽略 */
@ExtendWith(MockitoExtension.class)
class ReportStepServiceTest {

    @Mock private ReportStepMapper reportStepMapper;
    @Mock private ReportMapper reportMapper;

    @InjectMocks
    private ReportStepService service;

    private static Report report(Long id, String status) {
        Report r = new Report();
        r.setId(id);
        r.setStatus(status);
        return r;
    }

    private static ReportStep step(int index, String phase, String status) {
        ReportStep s = new ReportStep();
        s.setId((long) index);
        s.setReportId(1L);
        s.setStepIndex(index);
        s.setLabel("步骤" + index);
        s.setPhase(phase);
        s.setStatus(status);
        return s;
    }

    @Test
    @DisplayName("读取步骤：非终态报告把首个 pending 推导为 running，其余保持 pending；终态报告不推导")
    void listStepsDerivesRunning() {
        when(reportMapper.selectById(1L)).thenReturn(report(1L, "running"));
        when(reportStepMapper.selectList(any())).thenReturn(List.of(
                step(1, "login", "success"), step(2, "login", "pending"), step(3, "business", "pending")));

        ReportStepsResponse resp = service.listSteps(1L);

        assertThat(resp.getStatus()).isEqualTo("running");
        assertThat(resp.getFinished()).isFalse();
        assertThat(resp.getSteps()).extracting("status").containsExactly("success", "running", "pending");
        assertThat(resp.getSteps().get(1).getPhase()).isEqualTo("login");

        when(reportMapper.selectById(2L)).thenReturn(report(2L, "error"));
        when(reportStepMapper.selectList(any())).thenReturn(List.of(
                step(1, "business", "success"), step(2, "business", "error"), step(3, "business", "pending")));
        ReportStepsResponse done = service.listSteps(2L);
        assertThat(done.getFinished()).isTrue();
        assertThat(done.getSteps()).extracting("status").containsExactly("success", "error", "pending");
    }

    @Test
    @DisplayName("步骤 0（NLP 打开页面）：步骤计划落库、步骤结束与截图保存均允许序号 0")
    void allowsStepIndexZero(@TempDir Path tempDir) throws Exception {
        ReflectionTestUtils.setField(service, "stepsDirectory", tempDir.toString());
        when(reportMapper.selectById(8L)).thenReturn(report(8L, "running"));
        when(reportStepMapper.selectList(any())).thenReturn(java.util.Collections.emptyList());

        ReportStepPlanRequest plan = new ReportStepPlanRequest();
        plan.setExecutionId("exec-8");
        ReportStepPlanRequest.StepItem open = new ReportStepPlanRequest.StepItem();
        open.setIndex(0);
        open.setLabel("打开页面");
        open.setPhase("business");
        ReportStepPlanRequest.StepItem first = new ReportStepPlanRequest.StepItem();
        first.setIndex(1);
        first.setLabel("点击查询");
        first.setPhase("business");
        plan.setSteps(java.util.Arrays.asList(open, first));

        assertThat(service.planSteps(8L, plan)).isEqualTo(2);
        ArgumentCaptor<ReportStep> inserts = ArgumentCaptor.forClass(ReportStep.class);
        verify(reportStepMapper, times(2)).insert(inserts.capture());
        assertThat(inserts.getAllValues()).extracting(ReportStep::getStepIndex).containsExactly(0, 1);

        ReportStep opened = step(0, "business", "pending");
        opened.setReportId(8L);
        when(reportStepMapper.selectOne(any())).thenReturn(opened);
        ReportStepFinishRequest req = new ReportStepFinishRequest();
        req.setExecutionId("exec-8");
        req.setStatus("success");
        req.setDurationMs(120L);
        req.setScreenshot(Base64.getEncoder().encodeToString("open-shot".getBytes()));

        assertThat(service.finishStep(8L, 0, req)).isTrue();
        assertThat(opened.getStatus()).isEqualTo("success");
        assertThat(opened.getScreenshotPath()).isEqualTo("8/0.jpg");
        assertThat(Files.exists(tempDir.resolve("8/0.jpg"))).isTrue();
    }

    @Test
    @DisplayName("步骤结束：保存 JPEG 截图到 report-steps/{reportId}/{index}.jpg 并回写状态/耗时/错误")
    void finishStepSavesScreenshot(@TempDir Path tempDir) throws Exception {
        ReflectionTestUtils.setField(service, "stepsDirectory", tempDir.toString());
        when(reportMapper.selectById(9L)).thenReturn(report(9L, "running"));
        ReportStep row = step(2, "business", "pending");
        row.setReportId(9L);
        when(reportStepMapper.selectOne(any())).thenReturn(row);

        ReportStepFinishRequest req = new ReportStepFinishRequest();
        req.setExecutionId("exec-9");
        req.setStatus("error");
        req.setDurationMs(350L);
        req.setErrorMessage("断言失败：找不到按钮");
        req.setScreenshot(Base64.getEncoder().encodeToString("jpeg-data".getBytes()));

        boolean updated = service.finishStep(9L, 2, req);
        assertThat(updated).isTrue();
        ArgumentCaptor<ReportStep> captor = ArgumentCaptor.forClass(ReportStep.class);
        verify(reportStepMapper).updateById(captor.capture());
        ReportStep saved = captor.getValue();
        assertThat(saved.getStatus()).isEqualTo("error");
        assertThat(saved.getDurationMs()).isEqualTo(350L);
        assertThat(saved.getErrorMessage()).contains("断言失败");
        assertThat(saved.getScreenshotPath()).isEqualTo("9/2.jpg");
        assertThat(saved.getScreenshotUpdatedAt()).isNotNull();
        assertThat(saved.getFinishedAt()).isNotNull();
        assertThat(saved.getStartedAt()).isNotNull();
        Path file = tempDir.resolve("9/2.jpg");
        assertThat(Files.exists(file)).isTrue();
        assertThat(Files.readAllBytes(file)).isEqualTo("jpeg-data".getBytes());
    }

    @Test
    @DisplayName("步骤结束：报告已终态时忽略（取消后引擎迟到的上报不覆盖）")
    void finishStepIgnoresTerminalReport() {
        when(reportMapper.selectById(5L)).thenReturn(report(5L, "cancel"));
        ReportStepFinishRequest req = new ReportStepFinishRequest();
        req.setStatus("success");
        assertThat(service.finishStep(5L, 1, req)).isFalse();
        verify(reportStepMapper, never()).updateById(any());
        verify(reportStepMapper, never()).insert(any());
    }

    @Test
    @DisplayName("取消：仅把首个未完成步骤置 error（用户已取消），后续步骤保持 pending")
    void markCurrentStepCancelled() {
        ReportStep firstDone = step(1, "login", "success");
        ReportStep current = step(2, "business", "pending");
        ReportStep rest = step(3, "business", "pending");
        when(reportStepMapper.selectList(any())).thenReturn(List.of(firstDone, current, rest));

        int changed = service.markCurrentStepCancelled(1L, "用户已取消");

        assertThat(changed).isEqualTo(1);
        ArgumentCaptor<ReportStep> captor = ArgumentCaptor.forClass(ReportStep.class);
        verify(reportStepMapper).updateById(captor.capture());
        assertThat(captor.getValue().getStepIndex()).isEqualTo(2);
        assertThat(captor.getValue().getStatus()).isEqualTo("error");
        assertThat(captor.getValue().getErrorMessage()).isEqualTo("用户已取消");
        assertThat(captor.getValue().getFinishedAt()).isNotNull();
    }
}
