package com.smarttesting.platform.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.smarttesting.platform.entity.ExecutionJob;
import com.smarttesting.platform.entity.ExecutionNode;
import com.smarttesting.platform.entity.ExecutionRecord;
import com.smarttesting.platform.entity.Report;
import com.smarttesting.platform.entity.TestCase;
import com.smarttesting.platform.mapper.ExecutionJobMapper;
import com.smarttesting.platform.mapper.ExecutionRecordMapper;
import com.smarttesting.platform.mapper.ReportMapper;
import com.smarttesting.platform.mapper.TestCaseMapper;
import com.smarttesting.platform.model.ExecuteStatusResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 执行作业状态账本：节点上报的作业事件、心跳对账（作业丢失 / 取消下发）、取消、状态查询。
 * 平台节点链路上，用例记录从 PENDING 直接到终态；"是否在运行"由作业状态与作业内顺序推导（design D6）。
 */
@Service
public class ExecutionJobStateService {

    private static final Logger log = LoggerFactory.getLogger(ExecutionJobStateService.class);

    public static final String REASON_WAIT_NODE = "等待可用执行节点";
    public static final String REASON_WAIT_PREVIOUS = "等待前序用例";

    static final String REASON_NODE_LOST = "执行节点失联，作业已终止";
    static final String REASON_JOB_LOST = "执行作业丢失：执行节点已不再运行该作业";
    static final String REASON_CANCELLED = "执行已取消";
    static final String REASON_NO_RESULT = "作业已结束，但未收到该用例的执行结果";

    /** 节点上报 STARTED / EXITED / START_FAILED */
    public static final String EVENT_STARTED = "STARTED";
    public static final String EVENT_EXITED = "EXITED";
    public static final String EVENT_START_FAILED = "START_FAILED";

    private static final Set<String> UNFINISHED = Set.of("PENDING", "RUNNING");

    @Resource
    private ExecutionJobMapper executionJobMapper;

    @Resource
    private ExecutionRecordMapper executionRecordMapper;

    @Resource
    private TestCaseMapper testCaseMapper;

    @Resource
    private ReportMapper reportMapper;

    @Resource
    private ExecutionReportService executionReportService;

    /**
     * 处理节点上报的作业事件。作业不存在或不属于该节点时返回 false。
     */
    public boolean handleEvent(String jobId, String nodeId, Map<String, Object> event) {
        ExecutionJob job = executionJobMapper.selectByIdPlain(jobId);
        if (job == null || (job.getNodeId() != null && !job.getNodeId().equals(nodeId))) return false;
        String type = event == null ? null : String.valueOf(event.get("type"));
        if (EVENT_STARTED.equals(type)) {
            if (ExecutionJob.STATUS_DISPATCHED.equals(job.getStatus())) {
                job.setStatus(ExecutionJob.STATUS_RUNNING);
                job.setStartedAt(LocalDateTime.now());
                job.setMissedHeartbeats(0);
                executionJobMapper.updateById(job);
                log.info("[JobState] 作业已启动: jobId={}, nodeId={}", jobId, nodeId);
            }
            return true;
        }
        if (EVENT_EXITED.equals(type) || EVENT_START_FAILED.equals(type)) {
            finishByEvent(job, type, event);
            return true;
        }
        return false;
    }

    /** EXITED：按是否请求过取消与退出码得到作业终态；START_FAILED：作业失败 */
    void finishByEvent(ExecutionJob job, String type, Map<String, Object> event) {
        boolean cancelled = Integer.valueOf(1).equals(job.getCancelRequested())
                || Boolean.TRUE.equals(event.get("cancelled"));
        Integer exitCode = event.get("exitCode") instanceof Number ? ((Number) event.get("exitCode")).intValue() : null;
        String status;
        String error = null;
        if (EVENT_START_FAILED.equals(type)) {
            status = ExecutionJob.STATUS_FAILED;
            error = "执行引擎容器启动失败" + (event.get("error") != null ? "：" + event.get("error") : "");
        } else if (cancelled) {
            status = ExecutionJob.STATUS_CANCELLED;
            error = REASON_CANCELLED;
        } else if (exitCode != null && exitCode != 0) {
            status = ExecutionJob.STATUS_FAILED;
            error = "执行引擎异常退出（退出码 " + exitCode + "）"
                    + (Boolean.TRUE.equals(event.get("timedOut")) ? "，已超过最大运行时长" : "");
        } else {
            status = ExecutionJob.STATUS_SUCCESS;
        }
        String recordReason = status.equals(ExecutionJob.STATUS_CANCELLED) ? REASON_CANCELLED
                : status.equals(ExecutionJob.STATUS_FAILED) && error != null ? error : REASON_NO_RESULT;
        finishJob(job, status, error, recordReason);
    }

    /**
     * 把作业置为终态，并把仍未到终态的用例记录置为 FAILED（写失败报告与用例状态）。
     * 作业已是终态时不做任何事（事件重复上报、对账与事件并发时只有一次生效）。
     */
    public boolean finishJob(ExecutionJob job, String status, String error, String recordReason) {
        if (executionJobMapper.finish(job.getId(), status, error, LocalDateTime.now()) != 1) return false;
        job.setStatus(status);
        job.setError(error);
        job.setFinishedAt(LocalDateTime.now());
        String reportStatus = ExecutionJob.STATUS_CANCELLED.equals(status)
                ? com.smarttesting.platform.util.ReportConstants.STATUS_CANCEL
                : com.smarttesting.platform.util.ReportConstants.STATUS_ERROR;
        int failed = failUnfinishedRecords(job.getId(), recordReason, reportStatus);
        log.info("[JobState] 作业到达终态: jobId={}, status={}, error={}, 未完成用例={}条", job.getId(), status, error, failed);
        return true;
    }

    /** 节点失联 / 作业丢失等平台侧判定失败时调用 */
    public boolean failJob(ExecutionJob job, String reason) {
        return finishJob(job, ExecutionJob.STATUS_FAILED, reason, reason);
    }

    int failUnfinishedRecords(String jobId, String reason) {
        return failUnfinishedRecords(jobId, reason, com.smarttesting.platform.util.ReportConstants.STATUS_ERROR);
    }

    int failUnfinishedRecords(String jobId, String reason, String reportStatus) {
        List<ExecutionRecord> records = executionRecordMapper.selectUnfinishedByJobId(jobId);
        if (records.isEmpty()) return 0;
        executionRecordMapper.finishUnfinishedByJobId(jobId, "FAILED", LocalDateTime.now());
        for (ExecutionRecord record : records) {
            TestCase testCase = testCaseMapper.selectById(record.getCaseId());
            if (testCase != null) {
                testCase.setStatus("FAILED");
                testCase.setExecutedAt(LocalDateTime.now());
                testCaseMapper.updateById(testCase);
            }
            Report existing = executionReportService.completeByExecutionId(record.getExecutionId(), reportStatus,
                    null, null, reason, LocalDateTime.now());
            if (existing == null) {
                Report report = new Report();
                report.setCaseId(record.getCaseId());
                report.setBatchId(record.getBatchId());
                report.setType(com.smarttesting.platform.util.ReportConstants.TYPE_SINGLE);
                report.setStatus(reportStatus);
                report.setName(com.smarttesting.platform.util.ReportConstants.caseReportName(
                        testCase != null ? testCase.getName() : record.getCaseId(), LocalDateTime.now()));
                report.setProjectId(testCase != null ? testCase.getProjectId() : null);
                report.setDirectoryId(testCase != null ? testCase.getDirectoryId() : null);
                report.setError(reason);
                report.setEnvironmentId(record.getEnvironmentId());
                report.setFinishedAt(LocalDateTime.now());
                report.setCreatedAt(LocalDateTime.now());
                executionReportService.upsertSingleReport(report, record.getExecutionId());
            }
        }
        return records.size();
    }

    /**
     * 心跳对账：节点在线但连续两次心跳未上报某作业 → 作业丢失，置失败。
     * 返回需要该节点停止并清理的作业 ID（已请求取消的、平台已不认的）。
     */
    public List<String> onHeartbeat(ExecutionNode node, List<String> runningJobIds) {
        Set<String> running = new HashSet<>(runningJobIds == null ? List.of() : runningJobIds);
        Set<String> cancel = new HashSet<>();
        for (String id : running) {
            ExecutionJob reported = executionJobMapper.selectByIdPlain(id);
            if (reported == null || !node.getId().equals(reported.getNodeId()) || !reported.isActive()) {
                // 节点重启后找回的容器，其作业在平台已被终结或已回队列：让 agent 停掉并清理
                cancel.add(id);
            }
        }
        for (ExecutionJob job : executionJobMapper.selectActiveByNode(node.getId())) {
            if (Integer.valueOf(1).equals(job.getCancelRequested())) {
                cancel.add(job.getId());
            }
            if (running.contains(job.getId())) {
                if (job.getMissedHeartbeats() != null && job.getMissedHeartbeats() != 0) {
                    job.setMissedHeartbeats(0);
                    executionJobMapper.updateById(job);
                }
                continue;
            }
            int missed = (job.getMissedHeartbeats() == null ? 0 : job.getMissedHeartbeats()) + 1;
            job.setMissedHeartbeats(missed);
            executionJobMapper.updateById(job);
            if (missed >= 2) {
                log.warn("[JobState] 作业丢失: jobId={}, nodeId={}, 连续 {} 次心跳未上报", job.getId(), node.getId(), missed);
                failJob(job, REASON_JOB_LOST);
            }
        }
        return new ArrayList<>(cancel);
    }

    /**
     * 取消整个执行单元：排队中的作业立即取消；已派发的登记取消请求，经心跳下发，节点停止容器后上报 EXITED。
     * 重复取消幂等。返回取消后的作业；作业不存在返回 null。
     */
    public ExecutionJob cancel(String jobId) {
        ExecutionJob job = executionJobMapper.selectByIdPlain(jobId);
        if (job == null) return null;
        if (job.isTerminal()) return job;
        job.setCancelRequested(1);
        executionJobMapper.updateById(job);
        if (ExecutionJob.STATUS_QUEUED.equals(job.getStatus())) {
            finishJob(job, ExecutionJob.STATUS_CANCELLED, REASON_CANCELLED, REASON_CANCELLED);
        } else {
            log.info("[JobState] 已登记取消请求，等待节点确认: jobId={}", jobId);
        }
        return job;
    }

    /**
     * 平台节点链路的状态查询：账本记录 + 作业状态 → 展示状态（design D6）。
     */
    public ExecuteStatusResponse statusOf(ExecutionRecord record) {
        ExecuteStatusResponse response = new ExecuteStatusResponse();
        response.setExecutionId(record.getExecutionId());
        response.setQueuePosition(-1);
        if (!UNFINISHED.contains(record.getStatus())) {
            response.setStatus("SUCCESS".equals(record.getStatus()) ? "completed" : "failed");
            response.setDuration(record.getDuration());
            Report report = reportMapper.selectOne(new LambdaQueryWrapper<Report>()
                    .eq(Report::getExecutionId, record.getExecutionId()).last("LIMIT 1"));
            if (report != null) {
                response.setReportUrl(report.getResult());
                response.setError(report.getError());
            }
            return response;
        }
        ExecutionJob job = record.getJobId() == null ? null : executionJobMapper.selectByIdPlain(record.getJobId());
        if (job == null || !job.isActive() && !ExecutionJob.STATUS_QUEUED.equals(job.getStatus())) {
            response.setStatus("failed");
            response.setError(REASON_NO_RESULT);
            return response;
        }
        if (ExecutionJob.STATUS_QUEUED.equals(job.getStatus())) {
            response.setStatus("queued");
            response.setQueuePosition(executionJobMapper.countQueuedBefore(job.getCreatedAt()) + 1);
            response.setReason(REASON_WAIT_NODE);
            return response;
        }
        ExecutionRecord current = executionRecordMapper.selectFirstUnfinishedByJobId(job.getId());
        if (current != null && current.getId().equals(record.getId())) {
            response.setStatus("running");
            response.setQueuePosition(0);
            return response;
        }
        response.setStatus("queued");
        response.setQueuePosition(executionRecordMapper.countUnfinishedBefore(job.getId(), record.getId()) + 1);
        response.setReason(REASON_WAIT_PREVIOUS);
        return response;
    }
}
