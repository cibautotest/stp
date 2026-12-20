package com.smarttesting.platform.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.smarttesting.platform.entity.ApiExchange;
import com.smarttesting.platform.entity.Environment;
import com.smarttesting.platform.entity.ExecutionRecord;
import com.smarttesting.platform.entity.PlanReport;
import com.smarttesting.platform.entity.Report;
import com.smarttesting.platform.entity.RootCauseAnalysis;
import com.smarttesting.platform.entity.TestPlan;
import com.smarttesting.platform.entity.User;
import com.smarttesting.platform.mapper.ApiExchangeMapper;
import com.smarttesting.platform.mapper.EnvironmentMapper;
import com.smarttesting.platform.mapper.ExecutionRecordMapper;
import com.smarttesting.platform.mapper.PlanReportMapper;
import com.smarttesting.platform.mapper.ReportMapper;
import com.smarttesting.platform.mapper.RootCauseAnalysisMapper;
import com.smarttesting.platform.mapper.TestPlanMapper;
import com.smarttesting.platform.mapper.UserMapper;
import com.smarttesting.platform.model.CaseExecutionConfig;
import com.smarttesting.platform.util.ReportConstants;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 测试计划报告服务：创建、收尾、取消、查询、改名、删除（级联用例报告）。
 */
@Service
public class PlanReportService {

    private static final Logger log = LoggerFactory.getLogger(PlanReportService.class);

    @Resource
    private PlanReportMapper planReportMapper;

    @Resource
    private TestPlanMapper testPlanMapper;

    @Resource
    private ReportMapper reportMapper;

    @Resource
    private ExecutionRecordMapper executionRecordMapper;

    @Resource
    private EnvironmentMapper environmentMapper;

    @Resource
    private UserMapper userMapper;

    @Resource
    private RootCauseAnalysisMapper rootCauseAnalysisMapper;

    @Resource
    private ApiExchangeMapper apiExchangeMapper;

    @Resource
    private ProjectService projectService;

    @Resource
    private ExecutionReportService executionReportService;

    @Resource
    private ReportStepService reportStepService;

    @Resource
    private ExecutionJobStateService executionJobStateService;

    @Resource
    private ExecuteServiceGateway executeServiceGateway;

    @Value("${reports.storage-directory:./data/reports}")
    private String storageDirectory;

    /** 计划开始执行：创建计划报告（running） */
    public PlanReport createPlanReport(TestPlan plan, String batchId, Long userId, String triggerType,
                                       String environmentId, int totalCases) {
        LocalDateTime now = LocalDateTime.now();
        PlanReport report = new PlanReport();
        report.setPlanId(plan.getId());
        report.setPlanName(plan.getName() == null ? "" : plan.getName());
        report.setBatchId(batchId);
        report.setName(ReportConstants.planReportName(plan.getName(), now));
        report.setProjectId(plan.getProjectId());
        report.setEnvironmentId(environmentId == null || environmentId.isBlank() ? null : environmentId.trim());
        String planConfig = plan.getExecutionConfig();
        report.setExecutionConfig(planConfig != null && !planConfig.isBlank() && CaseExecutionConfig.parse(planConfig) != null
                ? planConfig : null);
        report.setUserId(userId);
        report.setTriggerType(triggerType == null ? ReportConstants.TRIGGER_MANUAL : triggerType);
        report.setStatus(ReportConstants.PLAN_STATUS_RUNNING);
        report.setStartedAt(now);
        report.setTotalCases(totalCases);
        report.setSuccessCount(0);
        report.setFailedCount(0);
        report.setCancelCount(0);
        report.setCreatedAt(now);
        report.setUpdatedAt(now);
        planReportMapper.insert(report);
        syncPlanLastReportId(plan.getId(), report.getId());
        log.info("[PlanReport] 创建计划报告: id={}, planId={}, batchId={}, triggerType={}, total={}",
                report.getId(), plan.getId(), batchId, report.getTriggerType(), totalCases);
        return report;
    }

    /** 回写/重置测试计划的最新计划报告ID */
    private void syncPlanLastReportId(String planId, Long reportId) {
        if (planId == null || planId.isBlank()) return;
        testPlanMapper.update(null, new UpdateWrapper<TestPlan>()
                .eq("id", planId)
                .set("last_report_id", reportId));
    }

    public PlanReport findById(Long id) {
        return id == null ? null : planReportMapper.selectById(id);
    }

    public PlanReport findByBatchId(String batchId) {
        if (batchId == null || batchId.isBlank()) return null;
        List<PlanReport> list = planReportMapper.selectList(new QueryWrapper<PlanReport>()
                .eq("batch_id", batchId)
                .last("LIMIT 1"));
        return list.isEmpty() ? null : list.get(0);
    }

    /**
     * 所有关联用例报告到终态后置 completed，并回填计数、结束时间与耗时。
     * 仅 running 状态可收尾；取消态不覆盖。
     */
    public PlanReport finalizeIfComplete(Long planReportId) {
        PlanReport planReport = findById(planReportId);
        if (planReport == null || !ReportConstants.PLAN_STATUS_RUNNING.equals(planReport.getStatus())) return planReport;
        List<Report> cases = executionReportService.listByPlanReportId(planReportId);
        if (cases.isEmpty()) return planReport;
        for (Report r : cases) {
            if (!ReportConstants.isTerminal(r.getStatus())) return planReport;
        }
        LocalDateTime now = LocalDateTime.now();
        int success = 0, failed = 0, cancelled = 0;
        for (Report r : cases) {
            if (ReportConstants.STATUS_SUCCESS.equals(r.getStatus())) success++;
            else if (ReportConstants.STATUS_CANCEL.equals(r.getStatus())) cancelled++;
            else failed++;
        }
        PlanReport patch = new PlanReport();
        patch.setId(planReportId);
        patch.setStatus(ReportConstants.PLAN_STATUS_COMPLETED);
        patch.setFinishedAt(now);
        patch.setTotalCases(cases.size());
        patch.setSuccessCount(success);
        patch.setFailedCount(failed);
        patch.setCancelCount(cancelled);
        LocalDateTime start = planReport.getStartedAt() != null ? planReport.getStartedAt() : planReport.getCreatedAt();
        if (start != null) patch.setDuration(Math.max(Duration.between(start, now).toMillis(), 0L));
        planReportMapper.updateById(patch);
        log.info("[PlanReport] 计划报告完成: id={}, success={}, failed={}, cancel={}", planReportId, success, failed, cancelled);
        return planReportMapper.selectById(planReportId);
    }

    /** 合并报告就绪后回填地址并尝试收尾 */
    public void attachMergedReport(String batchId, String mergedReportPath, String mergedReportUrl) {
        PlanReport planReport = findByBatchId(batchId);
        if (planReport == null) return;
        PlanReport patch = new PlanReport();
        patch.setId(planReport.getId());
        if (mergedReportPath != null) patch.setMergedReportPath(mergedReportPath);
        if (mergedReportUrl != null) patch.setResult(mergedReportUrl);
        planReportMapper.updateById(patch);
        finalizeIfComplete(planReport.getId());
    }

    /** 每 5 秒扫描运行中的计划报告：全部用例终态即收尾（兜底回调/轮询） */
    @Scheduled(fixedDelay = 5000)
    public void scanRunningPlanReports() {
        LocalDateTime since = LocalDateTime.now().minusHours(24);
        List<PlanReport> running = planReportMapper.selectList(new QueryWrapper<PlanReport>()
                .eq("status", ReportConstants.PLAN_STATUS_RUNNING)
                .ge("created_at", since));
        for (PlanReport planReport : running) {
            try {
                finalizeIfComplete(planReport.getId());
            } catch (Exception e) {
                log.error("[PlanReport] 收尾计划报告失败: id={}", planReport.getId(), e);
            }
        }
    }

    /**
     * 停止执行中的计划：计划报告置 cancel，未终态用例报告全部置 cancel，并尽力通知执行端停止。
     */
    public PlanReport cancel(Long planReportId) {
        PlanReport planReport = findById(planReportId);
        if (planReport == null) throw new IllegalArgumentException("计划报告不存在");
        if (!ReportConstants.PLAN_STATUS_RUNNING.equals(planReport.getStatus())) {
            throw new IllegalStateException("仅执行中的计划报告可以停止");
        }
        LocalDateTime now = LocalDateTime.now();
        List<Report> cases = executionReportService.listByPlanReportId(planReportId);
        int success = 0, failed = 0, cancelled = 0;
        for (Report r : cases) {
            if (ReportConstants.isTerminal(r.getStatus())) {
                if (ReportConstants.STATUS_SUCCESS.equals(r.getStatus())) success++;
                else if (ReportConstants.STATUS_CANCEL.equals(r.getStatus())) cancelled++;
                else failed++;
            } else {
                executionReportService.cancelReport(r.getId(), now);
                reportStepService.markCurrentStepCancelled(r.getId(), "用户已取消");
                cancelled++;
            }
        }
        PlanReport patch = new PlanReport();
        patch.setId(planReportId);
        patch.setStatus(ReportConstants.PLAN_STATUS_CANCEL);
        patch.setFinishedAt(now);
        patch.setTotalCases(cases.size());
        patch.setSuccessCount(success);
        patch.setFailedCount(failed);
        patch.setCancelCount(cancelled);
        LocalDateTime start = planReport.getStartedAt() != null ? planReport.getStartedAt() : planReport.getCreatedAt();
        if (start != null) patch.setDuration(Math.max(Duration.between(start, now).toMillis(), 0L));
        planReportMapper.updateById(patch);

        signalCancellation(planReport.getBatchId());
        log.info("[PlanReport] 计划报告已取消: id={}, batchId={}, success={}, failed={}, cancel={}",
                planReportId, planReport.getBatchId(), success, failed, cancelled);
        return planReportMapper.selectById(planReportId);
    }

    private void signalCancellation(String batchId) {
        if (batchId == null || batchId.isBlank()) return;
        List<ExecutionRecord> records = executionRecordMapper.selectByBatchId(batchId);
        Set<String> jobIds = new HashSet<>();
        for (ExecutionRecord record : records) {
            if (record.getJobId() != null && !record.getJobId().isBlank()) {
                jobIds.add(record.getJobId());
            }
        }
        for (String jobId : jobIds) {
            try {
                executionJobStateService.cancel(jobId);
            } catch (Exception e) {
                log.warn("[PlanReport] 取消作业失败（忽略）: jobId={}, err={}", jobId, e.getMessage());
            }
        }
        for (ExecutionRecord record : records) {
            if (record.getJobId() != null && !record.getJobId().isBlank()) continue;
            String url = record.getExecuteServiceUrl();
            if (url == null || url.isBlank()) continue;
            try {
                executeServiceGateway.cancel(url, record.getExecutionId());
            } catch (Exception e) {
                log.warn("[PlanReport] 取消本地执行失败（忽略）: executionId={}, err={}", record.getExecutionId(), e.getMessage());
            }
        }
    }

    public IPage<PlanReport> pagePlanReports(int pageNum, int pageSize, Long userId, String role,
                                             String projectId, String environmentId, Long executorId,
                                             String triggerType, String status) {
        QueryWrapper<PlanReport> wrapper = new QueryWrapper<>();
        if (!"sysadmin".equals(role) && userId != null) {
            List<String> accessible = projectService.getAccessibleProjectIds(userId, role);
            if (accessible == null || accessible.isEmpty()) {
                return new Page<>(pageNum, pageSize);
            }
            wrapper.in("project_id", accessible);
        }
        if (projectId != null && !projectId.isBlank()) wrapper.eq("project_id", projectId);
        if (environmentId != null && !environmentId.isBlank()) wrapper.eq("environment_id", environmentId);
        if (executorId != null) wrapper.eq("user_id", executorId);
        if (triggerType != null && !triggerType.isBlank()) wrapper.eq("trigger_type", triggerType);
        if (status != null && !status.isBlank()) wrapper.eq("status", status);
        wrapper.orderByDesc("created_at");
        IPage<PlanReport> result = planReportMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
        attachDisplayFields(result.getRecords());
        return result;
    }

    public PlanReport getDetail(Long id) {
        PlanReport report = findById(id);
        if (report == null) return null;
        attachDisplayFields(List.of(report));
        if ((report.getExecutionConfig() == null || report.getExecutionConfig().isBlank())
                && report.getPlanId() != null && !report.getPlanId().isBlank()) {
            TestPlan plan = testPlanMapper.selectById(report.getPlanId());
            if (plan != null && plan.getExecutionConfig() != null && !plan.getExecutionConfig().isBlank()) {
                report.setExecutionConfig(plan.getExecutionConfig());
                report.setExecutionConfigLegacy(true);
            }
        }
        return report;
    }

    public void attachDisplayFields(List<PlanReport> reports) {
        if (reports == null || reports.isEmpty()) return;
        Set<String> envIds = reports.stream().map(PlanReport::getEnvironmentId)
                .filter(id -> id != null && !id.isBlank()).collect(Collectors.toSet());
        Map<String, String> envNames = new HashMap<>();
        if (!envIds.isEmpty()) {
            for (Environment env : environmentMapper.selectList(new QueryWrapper<Environment>()
                    .select("id", "name").in("id", new ArrayList<>(envIds)))) {
                envNames.put(env.getId(), env.getName());
            }
        }
        Set<Long> userIds = reports.stream().map(PlanReport::getUserId)
                .filter(id -> id != null).collect(Collectors.toSet());
        Map<Long, String> userNames = new HashMap<>();
        if (!userIds.isEmpty()) {
            for (User user : userMapper.selectBatchIds(userIds)) {
                userNames.put(user.getId(), displayName(user));
            }
        }
        for (PlanReport r : reports) {
            r.setEnvironmentName(r.getEnvironmentId() == null ? null : envNames.get(r.getEnvironmentId()));
            r.setUserName(r.getUserId() == null ? null : userNames.get(r.getUserId()));
            int total = r.getTotalCases() == null ? 0 : r.getTotalCases();
            int success = r.getSuccessCount() == null ? 0 : r.getSuccessCount();
            r.setSuccessRate(total <= 0 ? 0.0 : (double) success / total);
        }
    }

    public boolean canAccess(PlanReport report, Long userId, String role) {
        if (report == null) return false;
        if ("sysadmin".equals(role)) return true;
        if (userId == null || report.getProjectId() == null) return false;
        List<String> ids = projectService.getAccessibleProjectIds(userId, role);
        return ids != null && ids.contains(report.getProjectId());
    }

    public PlanReport rename(Long id, String name) {
        PlanReport existing = findById(id);
        if (existing == null) return null;
        PlanReport patch = new PlanReport();
        patch.setId(id);
        patch.setName(name.trim());
        planReportMapper.updateById(patch);
        return findById(id);
    }

    /** 删除计划报告（仅 completed / cancel）并级联删除用例报告、HTML、接口记录、根因分析 */
    public boolean delete(Long id) {
        PlanReport planReport = findById(id);
        if (planReport == null) return false;
        if (!ReportConstants.PLAN_STATUS_COMPLETED.equals(planReport.getStatus())
                && !ReportConstants.PLAN_STATUS_CANCEL.equals(planReport.getStatus())) {
            throw new IllegalStateException("仅已完成或已取消的计划报告可以删除");
        }
        List<Report> cases = executionReportService.listByPlanReportId(id);
        for (Report report : cases) {
            deleteCaseReportCascade(report);
        }
        deleteArchivedFile(planReport.getMergedReportPath());
        planReportMapper.deleteById(id);
        TestPlan plan = planReport.getPlanId() == null ? null : testPlanMapper.selectById(planReport.getPlanId());
        if (plan != null && id.equals(plan.getLastReportId())) {
            PlanReport latest = planReportMapper.selectOne(new QueryWrapper<PlanReport>()
                    .eq("plan_id", planReport.getPlanId())
                    .orderByDesc("id")
                    .last("LIMIT 1"));
            syncPlanLastReportId(planReport.getPlanId(), latest == null ? null : latest.getId());
        }
        log.info("[PlanReport] 已删除计划报告及关联用例报告: id={}, cases={}", id, cases.size());
        return true;
    }

    private void deleteCaseReportCascade(Report report) {
        deleteArchivedFile(report.getMergedReportPath());
        deleteArchivedFile(extractExecutionIdFromResult(report.getResult()));
        if (report.getId() != null) {
            rootCauseAnalysisMapper.delete(new QueryWrapper<RootCauseAnalysis>().eq("report_id", report.getId()));
            apiExchangeMapper.delete(new QueryWrapper<ApiExchange>().eq("report_id", report.getId()));
        }
        reportMapper.deleteById(report.getId());
    }

    private String extractExecutionIdFromResult(String result) {
        if (result == null) return null;
        String prefix = "/api/platform/reports/content/";
        if (result.startsWith(prefix)) {
            String id = result.substring(prefix.length());
            if (id.matches("[A-Za-z0-9_-]{1,128}")) return id;
        }
        return null;
    }

    private void deleteArchivedFile(String identifier) {
        if (identifier == null || identifier.isBlank() || !identifier.matches("[A-Za-z0-9_-]{1,128}")) return;
        try {
            Path dir = Path.of(storageDirectory).toAbsolutePath().normalize();
            Path file = dir.resolve(identifier + ".html").normalize();
            if (file.startsWith(dir)) Files.deleteIfExists(file);
        } catch (Exception ignored) {
            // 数据库删除为准，残留文件可后续清理
        }
    }

    private static String displayName(User user) {
        if (user == null) return null;
        if (user.getDisplayName() != null && !user.getDisplayName().isBlank()) return user.getDisplayName();
        return user.getUsername();
    }
}
