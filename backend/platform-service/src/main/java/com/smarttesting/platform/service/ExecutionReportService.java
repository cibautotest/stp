package com.smarttesting.platform.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.smarttesting.platform.entity.Report;
import com.smarttesting.platform.entity.TestCase;
import com.smarttesting.platform.mapper.ApiExchangeMapper;
import com.smarttesting.platform.mapper.ReportMapper;
import com.smarttesting.platform.util.ReportConstants;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 执行报告生命周期服务：
 * 预创建报告（starting/pending）→ 执行端 started 回调置 running → 终态回调/轮询收敛 success/error/cancel。
 * 回调路径与定时同步路径共用，按 reportId / executionId 幂等更新，防止一次执行生成多份报告。
 */
@Service
public class ExecutionReportService {

    private static final Logger log = LoggerFactory.getLogger(ExecutionReportService.class);

    @Resource
    private ReportMapper reportMapper;

    @Resource
    private ApiExchangeMapper apiExchangeMapper;

    public Report findById(Long id) {
        return id == null ? null : reportMapper.selectById(id);
    }

    public Report findByExecutionId(String executionId) {
        if (executionId == null || executionId.isBlank()) return null;
        List<Report> list = reportMapper.selectList(new QueryWrapper<Report>()
                .eq("execution_id", executionId)
                .orderByDesc("id")
                .last("LIMIT 1"));
        return list.isEmpty() ? null : list.get(0);
    }

    /** 批次内某用例是否已有报告（提交前校验失败时判断是否需要补建失败报告） */
    public Report findByBatchIdAndCaseId(String batchId, String caseId) {
        if (batchId == null || batchId.isBlank() || caseId == null || caseId.isBlank()) return null;
        List<Report> list = reportMapper.selectList(new QueryWrapper<Report>()
                .eq("batch_id", batchId)
                .eq("case_id", caseId)
                .eq("type", ReportConstants.TYPE_SINGLE)
                .orderByDesc("id")
                .last("LIMIT 1"));
        return list.isEmpty() ? null : list.get(0);
    }

    public List<Report> listByPlanReportId(Long planReportId) {
        if (planReportId == null) return List.of();
        return reportMapper.selectList(new QueryWrapper<Report>()
                .eq("plan_report_id", planReportId)
                .orderByAsc("id"));
    }

    /** 预创建用例报告（SINGLE），返回带 id 的报告 */
    public Report createCaseReport(TestCase testCase, Long userId, String triggerType, String environmentId,
                                   Long planReportId, String batchId, String status) {
        return createCaseReport(testCase, userId, triggerType, environmentId, planReportId, batchId, status, null);
    }

    /** 预创建用例报告（SINGLE），并保存本次执行配置快照 */
    public Report createCaseReport(TestCase testCase, Long userId, String triggerType, String environmentId,
                                   Long planReportId, String batchId, String status, String executionConfig) {
        LocalDateTime now = LocalDateTime.now();
        Report report = new Report();
        report.setCaseId(testCase.getId());
        report.setType(ReportConstants.TYPE_SINGLE);
        report.setName(ReportConstants.caseReportName(testCase.getName(), now));
        report.setProjectId(testCase.getProjectId());
        report.setDirectoryId(testCase.getDirectoryId());
        report.setUserId(userId);
        report.setTriggerType(triggerType == null ? ReportConstants.TRIGGER_MANUAL : triggerType);
        report.setEnvironmentId(environmentId);
        report.setPlanReportId(planReportId);
        report.setBatchId(batchId);
        report.setStatus(status == null ? ReportConstants.STATUS_STARTING : status);
        report.setNlp(testCase.getNlp());
        report.setUrl(testCase.getUrl());
        report.setYamlFlow(testCase.getYamlFlow());
        report.setExecutionConfig(executionConfig);
        report.setCreatedAt(now);
        reportMapper.insert(report);
        log.info("[Report] 预创建用例报告: reportId={}, caseId={}, status={}, planReportId={}, batchId={}",
                report.getId(), testCase.getId(), report.getStatus(), planReportId, batchId);
        return report;
    }

    /** 直接写入一份已组装好的报告（兜底/批量失败补建） */
    public Report createReport(Report report) {
        if (report.getCreatedAt() == null) report.setCreatedAt(LocalDateTime.now());
        reportMapper.insert(report);
        return report;
    }

    /** 预创建手动批量合并报告（BATCH） */
    public Report createBatchReport(String projectId, String batchId, Long userId, String triggerType,
                                    String environmentId, String nlp) {
        LocalDateTime now = LocalDateTime.now();
        Report report = new Report();
        report.setCaseId("");
        report.setBatchId(batchId);
        report.setType(ReportConstants.TYPE_BATCH);
        report.setName(ReportConstants.batchReportName(now));
        report.setProjectId(projectId);
        report.setUserId(userId);
        report.setTriggerType(triggerType == null ? ReportConstants.TRIGGER_MANUAL : triggerType);
        report.setEnvironmentId(environmentId);
        report.setStatus(ReportConstants.STATUS_STARTING);
        report.setNlp(nlp);
        report.setCreatedAt(now);
        reportMapper.insert(report);
        log.info("[Report] 预创建批量报告: reportId={}, batchId={}, triggerType={}", report.getId(), batchId, report.getTriggerType());
        return report;
    }

    /** 派发成功后回填 executionId，并关联接口报文 */
    public void bindExecutionId(Long reportId, String executionId) {
        if (reportId == null || executionId == null || executionId.isBlank()) return;
        Report patch = new Report();
        patch.setId(reportId);
        patch.setExecutionId(executionId);
        reportMapper.updateById(patch);
        apiExchangeMapper.updateReportIdByExecutionId(executionId, reportId);
    }

    /**
     * 执行端 started 回调：starting / pending / running → running，并回填 startedAt。
     * 已终态（success/error/cancel）不回退。
     */
    public boolean markRunning(String reportId, String executionId, LocalDateTime startedAt) {
        Report report = resolveReport(reportId, executionId);
        if (report == null) return false;
        if (ReportConstants.isTerminal(report.getStatus())) return false;
        Report patch = new Report();
        patch.setId(report.getId());
        patch.setStatus(ReportConstants.STATUS_RUNNING);
        if (report.getStartedAt() == null) {
            patch.setStartedAt(startedAt == null ? LocalDateTime.now() : startedAt);
        }
        if ((report.getExecutionId() == null || report.getExecutionId().isBlank())
                && executionId != null && !executionId.isBlank()) {
            patch.setExecutionId(executionId);
        }
        reportMapper.updateById(patch);
        if (executionId != null && !executionId.isBlank()) {
            apiExchangeMapper.updateReportIdByExecutionId(executionId, report.getId());
        }
        log.info("[Report] 报告开始执行: reportId={}, executionId={}", report.getId(), executionId);
        return true;
    }

    /**
     * 终态写入：success/error/cancel。
     * - 已终态：cancel 报告只补结果/日志/耗时，不改状态；其它终态不覆盖首次结果。
     * - 未终态：写入状态、耗时、结果、错误、结束时间。
     */
    public Report completeReport(String reportId, String executionId, String terminalStatus, Long duration,
                                 String resultUrl, String error, String logs, LocalDateTime finishedAt) {
        Report report = resolveReport(reportId, executionId);
        if (report == null) return null;
        String status = ReportConstants.normalizeTerminalStatus(terminalStatus);
        LocalDateTime now = finishedAt == null ? LocalDateTime.now() : finishedAt;

        if (ReportConstants.isTerminal(report.getStatus())) {
            Report patch = new Report();
            patch.setId(report.getId());
            boolean changed = false;
            if ((report.getResult() == null || report.getResult().isBlank()) && resultUrl != null && !resultUrl.isBlank()) {
                patch.setResult(resultUrl);
                changed = true;
            }
            if ((report.getLogs() == null || report.getLogs().isBlank()) && logs != null && !logs.isBlank()) {
                patch.setLogs(logs);
                changed = true;
            }
            if (report.getDuration() == null && duration != null) {
                patch.setDuration(duration);
                changed = true;
            }
            if (ReportConstants.STATUS_CANCEL.equals(report.getStatus())
                    && (report.getError() == null || report.getError().isBlank())
                    && error != null && !error.isBlank()) {
                patch.setError(error);
                changed = true;
            }
            if (changed) reportMapper.updateById(patch);
            return reportMapper.selectById(report.getId());
        }

        Report patch = new Report();
        patch.setId(report.getId());
        patch.setStatus(status);
        patch.setFinishedAt(now);
        if (duration != null) {
            patch.setDuration(duration);
        } else {
            LocalDateTime start = report.getStartedAt() != null ? report.getStartedAt() : report.getCreatedAt();
            if (start != null) patch.setDuration(Math.max(Duration.between(start, now).toMillis(), 0L));
        }
        if (resultUrl != null && !resultUrl.isBlank()) patch.setResult(resultUrl);
        if (error != null && !error.isBlank()) patch.setError(error);
        if (logs != null && !logs.isBlank()) patch.setLogs(logs);
        if ((report.getExecutionId() == null || report.getExecutionId().isBlank())
                && executionId != null && !executionId.isBlank()) {
            patch.setExecutionId(executionId);
        }
        if (report.getStartedAt() == null && !ReportConstants.STATUS_CANCEL.equals(status)) {
            // 未收到 started 回调就结束（如提交/启动失败）：以创建时间兜底
            patch.setStartedAt(report.getCreatedAt());
        }
        reportMapper.updateById(patch);
        if (executionId != null && !executionId.isBlank()) {
            apiExchangeMapper.updateReportIdByExecutionId(executionId, report.getId());
        }
        log.info("[Report] 报告到达终态: reportId={}, executionId={}, status={}", report.getId(), executionId, status);
        return reportMapper.selectById(report.getId());
    }

    /** 按 executionId 写终态；找不到报告时返回 null（由调用方决定是否兜底创建） */
    public Report completeByExecutionId(String executionId, String terminalStatus, Long duration,
                                        String resultUrl, String error, LocalDateTime finishedAt) {
        Report report = findByExecutionId(executionId);
        if (report == null) return null;
        return completeReport(String.valueOf(report.getId()), executionId, terminalStatus, duration, resultUrl, error, null, finishedAt);
    }

    /** 按 executionId 置 running（执行端 started / 轮询发现运行中） */
    public boolean markRunningByExecutionId(String executionId, LocalDateTime startedAt) {
        Report report = findByExecutionId(executionId);
        if (report == null) return false;
        return markRunning(String.valueOf(report.getId()), executionId, startedAt);
    }

    /** 取消报告：仅未终态可取消 */
    public boolean cancelReport(Long reportId, LocalDateTime finishedAt) {
        Report report = reportId == null ? null : reportMapper.selectById(reportId);
        if (report == null || ReportConstants.isTerminal(report.getStatus())) return false;
        LocalDateTime now = finishedAt == null ? LocalDateTime.now() : finishedAt;
        Report patch = new Report();
        patch.setId(reportId);
        patch.setStatus(ReportConstants.STATUS_CANCEL);
        patch.setFinishedAt(now);
        LocalDateTime start = report.getStartedAt() != null ? report.getStartedAt() : report.getCreatedAt();
        if (start != null) patch.setDuration(Math.max(Duration.between(start, now).toMillis(), 0L));
        reportMapper.updateById(patch);
        return true;
    }

    private Report resolveReport(String reportId, String executionId) {
        if (reportId != null && !reportId.isBlank()) {
            try {
                Report report = reportMapper.selectById(Long.parseLong(reportId.trim()));
                if (report != null) return report;
            } catch (NumberFormatException ignored) {
                // fall through to executionId
            }
        }
        return findByExecutionId(executionId);
    }

    /**
     * 兼容旧调用：按 executionId 幂等写入 SINGLE 报告。
     * 新链路走预创建 + completeReport；此处保留给未迁移调用方/历史兜底。
     */
    public Report upsertSingleReport(Report report, String executionId) {
        String normalizedExecutionId = executionId != null && !executionId.isBlank() ? executionId : null;

        if (normalizedExecutionId != null) {
            List<Report> existing = reportMapper.selectList(new QueryWrapper<Report>()
                    .eq("execution_id", normalizedExecutionId)
                    .orderByDesc("id")
                    .last("LIMIT 1"));
            if (!existing.isEmpty()) {
                Report old = existing.get(0);
                report.setId(old.getId());
                report.setCreatedAt(old.getCreatedAt());
                report.setExecutionId(normalizedExecutionId);
                if (report.getStatus() != null) report.setStatus(ReportConstants.mapLegacyStatus(report.getStatus()));
                reportMapper.updateById(report);
                apiExchangeMapper.updateReportIdByExecutionId(normalizedExecutionId, old.getId());
                log.info("Report updated in place for executionId={}, reportId={}", normalizedExecutionId, old.getId());
                return report;
            }
        }

        report.setExecutionId(normalizedExecutionId);
        if (report.getStatus() != null) report.setStatus(ReportConstants.mapLegacyStatus(report.getStatus()));
        if (report.getCreatedAt() == null) {
            report.setCreatedAt(LocalDateTime.now());
        }
        reportMapper.insert(report);
        if (normalizedExecutionId != null) {
            apiExchangeMapper.updateReportIdByExecutionId(normalizedExecutionId, report.getId());
        }
        log.info("Report inserted for executionId={}, reportId={}", normalizedExecutionId, report.getId());
        return report;
    }
}
