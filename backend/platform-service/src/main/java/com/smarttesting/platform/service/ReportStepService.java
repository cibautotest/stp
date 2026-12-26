package com.smarttesting.platform.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.smarttesting.platform.entity.Report;
import com.smarttesting.platform.entity.ReportStep;
import com.smarttesting.platform.mapper.ReportMapper;
import com.smarttesting.platform.mapper.ReportStepMapper;
import com.smarttesting.platform.model.ReportStepFinishRequest;
import com.smarttesting.platform.model.ReportStepPlanRequest;
import com.smarttesting.platform.model.ReportStepSnapshotRequest;
import com.smarttesting.platform.model.ReportStepView;
import com.smarttesting.platform.model.ReportStepsResponse;
import com.smarttesting.platform.util.ReportConstants;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/**
 * 报告步骤执行记录服务：
 * - 步骤计划落库（初始 pending），读取时非终态报告推导首个 pending 为 running；
 * - 步骤结束写入状态/耗时/错误 + JPEG 截图落盘；
 * - 终态快照兜底对账；取消时当前步骤置 error；报告删除时清理步骤与截图。
 */
@Service
public class ReportStepService {

    private static final Logger log = LoggerFactory.getLogger(ReportStepService.class);

    private static final String STATUS_PENDING = "pending";
    private static final String STATUS_SUCCESS = "success";
    private static final String STATUS_ERROR = "error";
    private static final String PHASE_LOGIN = "login";
    private static final String PHASE_BUSINESS = "business";
    private static final int MAX_STEPS = 500;
    private static final int MAX_LABEL_LENGTH = 500;
    private static final int MAX_ERROR_LENGTH = 1000;
    private static final long MAX_SCREENSHOT_BYTES = 5L * 1024 * 1024;
    private static final String CANCEL_MESSAGE = "用户已取消";

    @Resource
    private ReportStepMapper reportStepMapper;

    @Resource
    private ReportMapper reportMapper;

    @Value("${reports.steps-directory:./data/report-steps}")
    private String stepsDirectory;

    /** 上报步骤计划（幂等：已存在已完成步骤时保留原数据，不覆盖） */
    public int planSteps(Long reportId, ReportStepPlanRequest request) {
        Report report = requireReport(reportId);
        if (ReportConstants.isTerminal(report.getStatus())) {
            log.warn("[ReportStep] 报告已终态，忽略步骤计划: reportId={}, status={}", reportId, report.getStatus());
            return 0;
        }
        List<ReportStep> existing = listRows(reportId);
        if (!existing.isEmpty()) {
            boolean hasCompleted = existing.stream().anyMatch(r -> !STATUS_PENDING.equals(r.getStatus()));
            if (hasCompleted) {
                log.warn("[ReportStep] 步骤已开始执行，忽略重复计划: reportId={}, existing={}", reportId, existing.size());
                return existing.size();
            }
            // 尚未有步骤完成：重复计划（网络重试）安全替换
            reportStepMapper.delete(new QueryWrapper<ReportStep>().eq("report_id", reportId));
        }
        if (request == null || request.getSteps() == null) return 0;
        List<ReportStepPlanRequest.StepItem> items = new ArrayList<>(request.getSteps());
        items.sort(Comparator.comparing(ReportStepPlanRequest.StepItem::getIndex, Comparator.nullsLast(Comparator.naturalOrder())));
        LocalDateTime now = LocalDateTime.now();
        int count = 0;
        java.util.Set<Integer> seen = new java.util.HashSet<>();
        for (ReportStepPlanRequest.StepItem item : items) {
            if (item == null || item.getIndex() == null || item.getIndex() < 0) continue;
            if (count >= MAX_STEPS) {
                log.warn("[ReportStep] 步骤计划超过上限 {}，已截断: reportId={}", MAX_STEPS, reportId);
                break;
            }
            if (!seen.add(item.getIndex())) continue;
            ReportStep row = new ReportStep();
            row.setReportId(reportId);
            row.setExecutionId(trimToNull(request.getExecutionId()));
            row.setStepIndex(item.getIndex());
            row.setLabel(truncate(trimToNull(item.getLabel()) == null ? "步骤 " + item.getIndex() : item.getLabel(), MAX_LABEL_LENGTH));
            row.setPhase(PHASE_LOGIN.equalsIgnoreCase(item.getPhase()) ? PHASE_LOGIN : PHASE_BUSINESS);
            row.setStatus(STATUS_PENDING);
            row.setCreatedAt(now);
            row.setUpdatedAt(now);
            reportStepMapper.insert(row);
            count++;
        }
        // 回填报告 executionId（若尚未绑定）
        if (report.getExecutionId() == null || report.getExecutionId().isBlank()) {
            String executionId = trimToNull(request.getExecutionId());
            if (executionId != null) {
                Report patch = new Report();
                patch.setId(reportId);
                patch.setExecutionId(executionId);
                reportMapper.updateById(patch);
            }
        }
        log.info("[ReportStep] 步骤计划已落库: reportId={}, count={}, executionId={}", reportId, count, request.getExecutionId());
        return count;
    }

    /** 单步结束：写入状态/耗时/错误并保存截图（报告已终态时忽略；序号 0 为 NLP 打开页面步骤） */
    public boolean finishStep(Long reportId, Integer index, ReportStepFinishRequest request) {
        if (index == null || index < 0) throw new IllegalArgumentException("步骤序号非法");
        Report report = requireReport(reportId);
        if (ReportConstants.isTerminal(report.getStatus())) {
            log.debug("[ReportStep] 报告已终态，忽略步骤结束事件: reportId={}, index={}, reportStatus={}", reportId, index, report.getStatus());
            return false;
        }
        String status = normalizeTerminalStatus(request.getStatus());
        ReportStep row = findRow(reportId, index);
        LocalDateTime now = LocalDateTime.now();
        if (row == null) {
            // 计划未到达/丢失时兜底建行，避免步骤状态与截图丢失
            row = new ReportStep();
            row.setReportId(reportId);
            row.setExecutionId(trimToNull(request.getExecutionId()));
            row.setStepIndex(index);
            row.setLabel("步骤 " + index);
            row.setPhase(PHASE_BUSINESS);
            row.setStatus(STATUS_PENDING);
            row.setCreatedAt(now);
            row.setUpdatedAt(now);
            reportStepMapper.insert(row);
        }
        row.setStatus(status);
        row.setDurationMs(request.getDurationMs());
        row.setErrorMessage(truncate(trimToNull(request.getErrorMessage()), MAX_ERROR_LENGTH));
        row.setFinishedAt(now);
        row.setStartedAt(request.getDurationMs() != null && request.getDurationMs() >= 0
                ? now.minus(Duration.ofMillis(request.getDurationMs())) : now);
        if ((row.getExecutionId() == null || row.getExecutionId().isBlank())
                && request.getExecutionId() != null && !request.getExecutionId().isBlank()) {
            row.setExecutionId(request.getExecutionId());
        }
        String screenshotBase64 = trimToNull(request.getScreenshot());
        if (screenshotBase64 != null) {
            String savedPath = saveScreenshot(reportId, index, screenshotBase64);
            if (savedPath != null) {
                row.setScreenshotPath(savedPath);
                row.setScreenshotUpdatedAt(now);
            }
        }
        row.setUpdatedAt(now);
        reportStepMapper.updateById(row);
        log.info("[ReportStep] 步骤完成: reportId={}, index={}, status={}, durationMs={}, hasScreenshot={}",
                reportId, index, status, request.getDurationMs(), row.getScreenshotPath() != null);
        return true;
    }

    /** 终态快照对账：补齐状态/耗时/错误（不含截图；不覆盖已有截图） */
    public int applySnapshot(Long reportId, ReportStepSnapshotRequest request) {
        Report report = requireReport(reportId);
        if (ReportConstants.isTerminal(report.getStatus())) return 0;
        if (request == null || request.getSteps() == null) return 0;
        LocalDateTime now = LocalDateTime.now();
        int changed = 0;
        for (ReportStepSnapshotRequest.StepItem item : request.getSteps()) {
            if (item == null || item.getIndex() == null || item.getIndex() < 0) continue;
            String status = normalizeTerminalStatus(item.getStatus());
            ReportStep row = findRow(reportId, item.getIndex());
            if (row == null) {
                row = new ReportStep();
                row.setReportId(reportId);
                row.setExecutionId(trimToNull(request.getExecutionId()));
                row.setStepIndex(item.getIndex());
                row.setLabel("步骤 " + item.getIndex());
                row.setPhase(PHASE_BUSINESS);
                row.setStatus(status);
                row.setDurationMs(item.getDurationMs());
                row.setErrorMessage(truncate(trimToNull(item.getErrorMessage()), MAX_ERROR_LENGTH));
                row.setFinishedAt(now);
                row.setStartedAt(item.getDurationMs() != null && item.getDurationMs() >= 0
                        ? now.minus(Duration.ofMillis(item.getDurationMs())) : now);
                row.setCreatedAt(now);
                row.setUpdatedAt(now);
                reportStepMapper.insert(row);
                changed++;
                continue;
            }
            boolean same = status.equals(row.getStatus())
                    && java.util.Objects.equals(item.getDurationMs(), row.getDurationMs())
                    && java.util.Objects.equals(truncate(trimToNull(item.getErrorMessage()), MAX_ERROR_LENGTH), row.getErrorMessage());
            if (same) continue;
            row.setStatus(status);
            row.setDurationMs(item.getDurationMs());
            row.setErrorMessage(truncate(trimToNull(item.getErrorMessage()), MAX_ERROR_LENGTH));
            row.setFinishedAt(now);
            if (row.getStartedAt() == null) {
                row.setStartedAt(item.getDurationMs() != null && item.getDurationMs() >= 0
                        ? now.minus(Duration.ofMillis(item.getDurationMs())) : now);
            }
            row.setUpdatedAt(now);
            reportStepMapper.updateById(row);
            changed++;
        }
        if (changed > 0) {
            log.info("[ReportStep] 终态快照对账更新: reportId={}, changed={}", reportId, changed);
        }
        return changed;
    }

    /** 查询报告步骤：非终态报告把首个 pending 推导为 running */
    public ReportStepsResponse listSteps(Long reportId) {
        Report report = requireReport(reportId);
        boolean finished = ReportConstants.isTerminal(report.getStatus());
        List<ReportStep> rows = listRows(reportId);
        List<ReportStepView> views = new ArrayList<>(rows.size());
        boolean runningAssigned = false;
        for (ReportStep row : rows) {
            ReportStepView view = new ReportStepView();
            view.setIndex(row.getStepIndex());
            view.setLabel(row.getLabel());
            view.setPhase(row.getPhase() == null ? PHASE_BUSINESS : row.getPhase());
            String status = row.getStatus() == null ? STATUS_PENDING : row.getStatus();
            if (!finished && STATUS_PENDING.equals(status) && !runningAssigned) {
                status = "running";
                runningAssigned = true;
            }
            view.setStatus(status);
            view.setDurationMs(row.getDurationMs());
            view.setErrorMessage(row.getErrorMessage());
            if (row.getScreenshotPath() != null && !row.getScreenshotPath().isBlank()) {
                long version = row.getScreenshotUpdatedAt() != null
                        ? row.getScreenshotUpdatedAt().atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                        : 0L;
                view.setScreenshotUrl("/api/platform/reports/" + reportId + "/steps/" + row.getStepIndex()
                        + "/screenshot?v=" + version);
                view.setScreenshotUpdatedAt(version);
            }
            views.add(view);
        }
        ReportStepsResponse response = new ReportStepsResponse();
        response.setReportId(reportId);
        response.setReportName(report.getName());
        response.setStatus(report.getStatus());
        response.setFinished(finished);
        response.setSteps(views);
        return response;
    }

    /** 步骤截图文件路径（不存在或越界返回 null） */
    public Path getScreenshotPath(Long reportId, Integer index) {
        if (reportId == null || index == null) return null;
        ReportStep row = findRow(reportId, index);
        if (row == null || row.getScreenshotPath() == null || row.getScreenshotPath().isBlank()) return null;
        Path root = Path.of(stepsDirectory).toAbsolutePath().normalize();
        Path target = root.resolve(row.getScreenshotPath()).normalize();
        if (!target.startsWith(root) || !Files.isRegularFile(target)) return null;
        return target;
    }

    /** 取消：当前未完成步骤（首个 pending）置 error */
    public int markCurrentStepCancelled(Long reportId, String message) {
        List<ReportStep> rows = listRows(reportId);
        String reason = truncate(trimToNull(message) == null ? CANCEL_MESSAGE : message, MAX_ERROR_LENGTH);
        LocalDateTime now = LocalDateTime.now();
        for (ReportStep row : rows) {
            if (STATUS_SUCCESS.equals(row.getStatus()) || STATUS_ERROR.equals(row.getStatus())) continue;
            row.setStatus(STATUS_ERROR);
            row.setErrorMessage(reason);
            row.setFinishedAt(now);
            row.setUpdatedAt(now);
            reportStepMapper.updateById(row);
            log.info("[ReportStep] 取消置当前步骤失败: reportId={}, index={}, reason={}", reportId, row.getStepIndex(), reason);
            return 1;
        }
        return 0;
    }

    /** 删除报告关联的全部步骤与截图目录 */
    public void deleteByReport(Long reportId) {
        if (reportId == null) return;
        reportStepMapper.delete(new QueryWrapper<ReportStep>().eq("report_id", reportId));
        Path root = Path.of(stepsDirectory).toAbsolutePath().normalize();
        Path dir = root.resolve(String.valueOf(reportId)).normalize();
        if (!dir.startsWith(root) || !Files.exists(dir)) return;
        try (Stream<Path> walk = Files.walk(dir)) {
            walk.sorted(Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException e) {
                    log.warn("[ReportStep] 删除步骤截图失败: {}", p, e);
                }
            });
        } catch (IOException e) {
            log.warn("[ReportStep] 清理步骤截图目录失败: reportId={}", reportId, e);
        }
    }

    // ── 内部工具 ──

    private Report requireReport(Long reportId) {
        Report report = reportId == null ? null : reportMapper.selectById(reportId);
        if (report == null) throw new IllegalArgumentException("报告不存在: " + reportId);
        return report;
    }

    private List<ReportStep> listRows(Long reportId) {
        return reportStepMapper.selectList(new QueryWrapper<ReportStep>()
                .eq("report_id", reportId)
                .orderByAsc("step_index"));
    }

    private ReportStep findRow(Long reportId, Integer index) {
        return reportStepMapper.selectOne(new QueryWrapper<ReportStep>()
                .eq("report_id", reportId)
                .eq("step_index", index)
                .last("LIMIT 1"));
    }

    private String normalizeTerminalStatus(String status) {
        if (STATUS_SUCCESS.equalsIgnoreCase(status)) return STATUS_SUCCESS;
        if (STATUS_ERROR.equalsIgnoreCase(status)) return STATUS_ERROR;
        throw new IllegalArgumentException("步骤状态非法: " + status);
    }

    /** 保存 JPEG 截图到 {stepsDirectory}/{reportId}/{index}.jpg，返回相对路径；失败只告警 */
    private String saveScreenshot(Long reportId, Integer index, String rawBase64) {
        String base64 = rawBase64;
        int comma = base64.indexOf(',');
        if (base64.startsWith("data:") && comma > 0) {
            base64 = base64.substring(comma + 1);
        }
        byte[] bytes;
        try {
            bytes = Base64.getDecoder().decode(base64.trim());
        } catch (IllegalArgumentException e) {
            log.warn("[ReportStep] 截图 base64 解码失败，忽略截图: reportId={}, index={}", reportId, index);
            return null;
        }
        if (bytes.length == 0 || bytes.length > MAX_SCREENSHOT_BYTES) {
            log.warn("[ReportStep] 截图大小非法，忽略截图: reportId={}, index={}, bytes={}", reportId, index, bytes.length);
            return null;
        }
        try {
            Path root = Path.of(stepsDirectory).toAbsolutePath().normalize();
            Path dir = root.resolve(String.valueOf(reportId)).normalize();
            if (!dir.startsWith(root)) return null;
            Files.createDirectories(dir);
            Path target = dir.resolve(index + ".jpg").normalize();
            if (!target.startsWith(dir)) return null;
            Path temp = Files.createTempFile(dir, index + "-", ".upload");
            try {
                Files.write(temp, bytes);
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } finally {
                Files.deleteIfExists(temp);
            }
            return reportId + "/" + index + ".jpg";
        } catch (IOException e) {
            log.warn("[ReportStep] 截图落盘失败: reportId={}, index={}", reportId, index, e);
            return null;
        }
    }

    private static String trimToNull(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String truncate(String value, int max) {
        if (value == null) return null;
        return value.length() > max ? value.substring(0, max) : value;
    }
}
