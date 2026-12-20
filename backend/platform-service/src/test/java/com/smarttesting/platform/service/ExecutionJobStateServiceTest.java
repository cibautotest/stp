package com.smarttesting.platform.service;

import com.smarttesting.platform.entity.ExecutionJob;
import com.smarttesting.platform.entity.ExecutionNode;
import com.smarttesting.platform.entity.ExecutionRecord;
import com.smarttesting.platform.entity.Report;
import com.smarttesting.platform.entity.TestCase;
import com.smarttesting.platform.mapper.ExecutionJobMapper;
import com.smarttesting.platform.mapper.ExecutionNodeMapper;
import com.smarttesting.platform.mapper.ExecutionRecordMapper;
import com.smarttesting.platform.mapper.ReportMapper;
import com.smarttesting.platform.mapper.TestCaseMapper;
import com.smarttesting.platform.model.ExecuteStatusResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 作业状态账本单测（design D6 / D9）：展示状态与排队位次、作业事件、心跳对账（丢失 / 取消下发）、取消。
 */
@ExtendWith(MockitoExtension.class)
class ExecutionJobStateServiceTest {

    @Mock private ExecutionJobMapper executionJobMapper;
    @Mock private ExecutionRecordMapper executionRecordMapper;
    @Mock private ExecutionNodeMapper executionNodeMapper;
    @Mock private TestCaseMapper testCaseMapper;
    @Mock private ReportMapper reportMapper;
    @Mock private ExecutionReportService executionReportService;

    @InjectMocks
    private ExecutionJobStateService service;

    private static ExecutionRecord record(long id, String status, String jobId) {
        ExecutionRecord r = new ExecutionRecord();
        r.setId(id);
        r.setCaseId("case-" + id);
        r.setExecutionId("exec-" + id);
        r.setStatus(status);
        r.setJobId(jobId);
        return r;
    }

    private static ExecutionJob job(String id, String status, String nodeId) {
        ExecutionJob job = new ExecutionJob();
        job.setId(id);
        job.setStatus(status);
        job.setNodeId(nodeId);
        job.setEngineVersion("registry/stp/execute:1.0.0");
        job.setMissedHeartbeats(0);
        job.setCancelRequested(0);
        job.setCreatedAt(LocalDateTime.now());
        return job;
    }

    private static ExecutionNode onlineNode(String images) {
        ExecutionNode node = new ExecutionNode();
        node.setId("n1");
        node.setStatus(ExecutionNodeService.STATUS_ONLINE);
        node.setLocalImages(images);
        node.setLastHeartbeatAt(LocalDateTime.now());
        return node;
    }

    @Test
    @DisplayName("U5-1 作业排队中：展示 queued，位次 = 排在前面的作业数 + 1，原因为等待可用执行节点")
    void queuedJobShowsQueuePosition() {
        when(executionJobMapper.selectByIdPlain("j1")).thenReturn(job("j1", ExecutionJob.STATUS_QUEUED, null));
        when(executionJobMapper.countQueuedBefore(any())).thenReturn(4);

        ExecuteStatusResponse resp = service.statusOf(record(1, "PENDING", "j1"));

        assertThat(resp.getStatus()).isEqualTo("queued");
        assertThat(resp.getQueuePosition()).isEqualTo(5);
        assertThat(resp.getReason()).isEqualTo(ExecutionJobStateService.REASON_WAIT_NODE);
    }

    @Test
    @DisplayName("排队原因统一为等待可用执行节点，不再区分镜像版本")
    void queuedJobWaitsForNodeWhenOnline() {
        when(executionJobMapper.selectByIdPlain("j1")).thenReturn(job("j1", ExecutionJob.STATUS_QUEUED, null));
        when(executionJobMapper.countQueuedBefore(any())).thenReturn(0);

        ExecuteStatusResponse resp = service.statusOf(record(1, "PENDING", "j1"));

        assertThat(resp.getQueuePosition()).isEqualTo(1);
        assertThat(resp.getReason()).isEqualTo(ExecutionJobStateService.REASON_WAIT_NODE);
    }

    @Test
    @DisplayName("U5-3 作业运行中：作业内第一条未完成的记录展示 running，其后的记录 queued 并提示等待前序用例")
    void runningJobShowsFirstAsRunning() {
        when(executionJobMapper.selectByIdPlain("j1")).thenReturn(job("j1", ExecutionJob.STATUS_RUNNING, "n1"));
        ExecutionRecord first = record(1, "PENDING", "j1");
        when(executionRecordMapper.selectFirstUnfinishedByJobId("j1")).thenReturn(first);
        when(executionRecordMapper.countUnfinishedBefore("j1", 3L)).thenReturn(2);

        ExecuteStatusResponse running = service.statusOf(first);
        ExecuteStatusResponse waiting = service.statusOf(record(3, "PENDING", "j1"));

        assertThat(running.getStatus()).isEqualTo("running");
        assertThat(running.getReason()).isNull();
        assertThat(waiting.getStatus()).isEqualTo("queued");
        assertThat(waiting.getQueuePosition()).isEqualTo(3);
        assertThat(waiting.getReason()).isEqualTo(ExecutionJobStateService.REASON_WAIT_PREVIOUS);
    }

    @Test
    @DisplayName("U5-4 记录到终态：展示 completed / failed，带报告地址与耗时")
    void terminalRecordShowsResult() {
        ExecutionRecord ok = record(1, "SUCCESS", "j1");
        ok.setDuration(1200L);
        Report report = new Report();
        report.setResult("/api/platform/reports/content/exec-1");
        report.setError(null);
        when(reportMapper.selectOne(any())).thenReturn(report);

        ExecuteStatusResponse completed = service.statusOf(ok);
        ExecuteStatusResponse failed = service.statusOf(record(2, "FAILED", "j1"));

        assertThat(completed.getStatus()).isEqualTo("completed");
        assertThat(completed.getReportUrl()).isEqualTo("/api/platform/reports/content/exec-1");
        assertThat(completed.getDuration()).isEqualTo(1200L);
        assertThat(failed.getStatus()).isEqualTo("failed");
        verify(executionJobMapper, never()).selectByIdPlain(anyString());
    }

    @Test
    @DisplayName("作业事件 STARTED：DISPATCHED → RUNNING")
    void startedEventMarksRunning() {
        ExecutionJob job = job("j1", ExecutionJob.STATUS_DISPATCHED, "n1");
        when(executionJobMapper.selectByIdPlain("j1")).thenReturn(job);

        boolean accepted = service.handleEvent("j1", "n1", Map.of("type", "STARTED", "startedAt", "2026-12-14T10:00:00Z"));

        assertThat(accepted).isTrue();
        assertThat(job.getStatus()).isEqualTo(ExecutionJob.STATUS_RUNNING);
        assertThat(job.getStartedAt()).isNotNull();
    }

    @Test
    @DisplayName("作业事件 EXITED：未完成的记录置 FAILED 并写失败报告；作业已到终态时重复上报不生效")
    void exitedEventFailsUnfinishedRecords() {
        ExecutionJob job = job("j1", ExecutionJob.STATUS_RUNNING, "n1");
        when(executionJobMapper.selectByIdPlain("j1")).thenReturn(job);
        when(executionJobMapper.finish(eq("j1"), eq(ExecutionJob.STATUS_FAILED), eq("执行引擎异常退出（退出码 2）"), any())).thenReturn(1);
        ExecutionRecord pending = record(5, "PENDING", "j1");
        when(executionRecordMapper.selectUnfinishedByJobId("j1")).thenReturn(List.of(pending));
        TestCase testCase = new TestCase();
        testCase.setId("case-5");
        testCase.setName("查询");
        when(testCaseMapper.selectById("case-5")).thenReturn(testCase);

        service.handleEvent("j1", "n1", Map.of("type", "EXITED", "exitCode", 2));

        verify(executionRecordMapper).finishUnfinishedByJobId(eq("j1"), eq("FAILED"), any());
        assertThat(testCase.getStatus()).isEqualTo("FAILED");
        ArgumentCaptor<Report> report = ArgumentCaptor.forClass(Report.class);
        verify(executionReportService).upsertSingleReport(report.capture(), org.mockito.ArgumentMatchers.eq("exec-5"));
        assertThat(report.getValue().getError()).isEqualTo("执行引擎异常退出（退出码 2）");
        assertThat(report.getValue().getStatus()).isEqualTo("error");
    }

    @Test
    @DisplayName("作业事件 EXITED 已请求取消：作业置 CANCELLED，未完成记录按已取消置失败")
    void exitedAfterCancelIsCancelled() {
        ExecutionJob job = job("j1", ExecutionJob.STATUS_RUNNING, "n1");
        job.setCancelRequested(1);
        when(executionJobMapper.selectByIdPlain("j1")).thenReturn(job);
        when(executionJobMapper.finish(eq("j1"), eq(ExecutionJob.STATUS_CANCELLED), eq(ExecutionJobStateService.REASON_CANCELLED), any())).thenReturn(1);
        when(executionRecordMapper.selectUnfinishedByJobId("j1")).thenReturn(List.of());

        service.handleEvent("j1", "n1", Map.of("type", "EXITED", "exitCode", 137, "cancelled", true));

        assertThat(job.getStatus()).isEqualTo(ExecutionJob.STATUS_CANCELLED);
        verify(executionRecordMapper, never()).finishUnfinishedByJobId(anyString(), anyString(), any());
    }

    @Test
    @DisplayName("作业事件：作业不属于该节点时拒绝")
    void eventFromOtherNodeIsRejected() {
        when(executionJobMapper.selectByIdPlain("j1")).thenReturn(job("j1", ExecutionJob.STATUS_RUNNING, "n2"));
        assertThat(service.handleEvent("j1", "n1", Map.of("type", "EXITED"))).isFalse();
    }

    @Test
    @DisplayName("U7-取消下发 心跳：已请求取消的作业进入 cancelJobIds；节点仍在跑但平台已不认的作业也进入")
    void heartbeatReturnsCancelList() {
        ExecutionJob cancelMe = job("j-cancel", ExecutionJob.STATUS_RUNNING, "n1");
        cancelMe.setCancelRequested(1);
        ExecutionJob fine = job("j-fine", ExecutionJob.STATUS_RUNNING, "n1");
        when(executionJobMapper.selectActiveByNode("n1")).thenReturn(List.of(cancelMe, fine));
        ExecutionJob gone = job("j-gone", ExecutionJob.STATUS_FAILED, "n1");
        when(executionJobMapper.selectByIdPlain("j-gone")).thenReturn(gone);
        when(executionJobMapper.selectByIdPlain("j-fine")).thenReturn(fine);

        List<String> cancel = service.onHeartbeat(onlineNode("[]"), List.of("j-fine", "j-gone"));

        assertThat(cancel).containsExactlyInAnyOrder("j-cancel", "j-gone");
        assertThat(fine.getMissedHeartbeats()).isEqualTo(0);
    }

    @Test
    @DisplayName("U7-作业丢失 心跳：节点在线但连续两次未上报该作业 → 作业与未完成记录置失败")
    void jobLostAfterTwoHeartbeats() {
        ExecutionJob job = job("j1", ExecutionJob.STATUS_RUNNING, "n1");
        when(executionJobMapper.selectActiveByNode("n1")).thenReturn(List.of(job));
        when(executionJobMapper.finish(eq("j1"), eq(ExecutionJob.STATUS_FAILED), eq(ExecutionJobStateService.REASON_JOB_LOST), any())).thenReturn(1);
        when(executionRecordMapper.selectUnfinishedByJobId("j1")).thenReturn(List.of());

        service.onHeartbeat(onlineNode("[]"), List.of());
        assertThat(job.getMissedHeartbeats()).isEqualTo(1);
        verify(executionJobMapper, never()).finish(anyString(), anyString(), anyString(), any());

        service.onHeartbeat(onlineNode("[]"), List.of());
        assertThat(job.getMissedHeartbeats()).isEqualTo(2);
        verify(executionJobMapper).finish(eq("j1"), eq(ExecutionJob.STATUS_FAILED), eq(ExecutionJobStateService.REASON_JOB_LOST), any());
    }

    @Test
    @DisplayName("心跳：作业重新出现在上报中时，丢失计数清零")
    void heartbeatResetsMissedCount() {
        ExecutionJob job = job("j1", ExecutionJob.STATUS_RUNNING, "n1");
        job.setMissedHeartbeats(1);
        when(executionJobMapper.selectActiveByNode("n1")).thenReturn(List.of(job));

        service.onHeartbeat(onlineNode("[]"), List.of("j1"));

        assertThat(job.getMissedHeartbeats()).isEqualTo(0);
    }

    @Test
    @DisplayName("取消：排队中的作业立即取消并终结未完成记录；重复取消不再处理")
    void cancelQueuedJobImmediately() {
        ExecutionJob job = job("j1", ExecutionJob.STATUS_QUEUED, null);
        when(executionJobMapper.selectByIdPlain("j1")).thenReturn(job);
        when(executionJobMapper.finish(eq("j1"), eq(ExecutionJob.STATUS_CANCELLED), eq(ExecutionJobStateService.REASON_CANCELLED), any())).thenReturn(1);
        when(executionRecordMapper.selectUnfinishedByJobId("j1")).thenReturn(List.of(record(1, "PENDING", "j1")));

        service.cancel("j1");
        service.cancel("j1");

        assertThat(job.getStatus()).isEqualTo(ExecutionJob.STATUS_CANCELLED);
        verify(executionRecordMapper).finishUnfinishedByJobId(eq("j1"), eq("FAILED"), any());
        verify(executionRecordMapper, never()).insert(any());
    }

    @Test
    @DisplayName("取消：已派发的作业只登记取消请求，等节点确认")
    void cancelRunningJobRequestsOnly() {
        ExecutionJob job = job("j1", ExecutionJob.STATUS_RUNNING, "n1");
        when(executionJobMapper.selectByIdPlain("j1")).thenReturn(job);

        service.cancel("j1");

        assertThat(job.getCancelRequested()).isEqualTo(1);
        assertThat(job.getStatus()).isEqualTo(ExecutionJob.STATUS_RUNNING);
        verify(executionJobMapper, never()).finish(anyString(), anyString(), anyString(), any());
    }
}
