package com.smarttesting.platform.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.smarttesting.platform.entity.Environment;
import com.smarttesting.platform.entity.Project;
import com.smarttesting.platform.entity.Report;
import com.smarttesting.platform.entity.ScheduledTask;
import com.smarttesting.platform.entity.ScheduledTaskCase;
import com.smarttesting.platform.entity.ScheduledTaskRun;
import com.smarttesting.platform.entity.TestCase;
import com.smarttesting.platform.entity.TestPlan;
import com.smarttesting.platform.mapper.EnvironmentMapper;
import com.smarttesting.platform.mapper.ProjectMapper;
import com.smarttesting.platform.mapper.ReportMapper;
import com.smarttesting.platform.mapper.ScheduledTaskCaseMapper;
import com.smarttesting.platform.mapper.ScheduledTaskMapper;
import com.smarttesting.platform.mapper.ScheduledTaskRunMapper;
import com.smarttesting.platform.mapper.TestCaseMapper;
import com.smarttesting.platform.mapper.TestPlanCaseMapper;
import com.smarttesting.platform.mapper.TestPlanMapper;
import com.smarttesting.platform.model.CronPreviewResponse;
import com.smarttesting.platform.model.ScheduledTaskRequest;
import com.smarttesting.platform.model.ScheduledTaskRunView;
import com.smarttesting.platform.model.ScheduledTaskView;
import com.smarttesting.platform.util.CronUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.BeanUtils;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 定时任务定义服务：CRUD、cron 校验、权限过滤、视图组装。
 */
@Service
public class ScheduledTaskService extends ServiceImpl<ScheduledTaskMapper, ScheduledTask> {

    private static final Logger log = LoggerFactory.getLogger(ScheduledTaskService.class);

    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final int NEXT_FIRE_PREVIEW_COUNT = 3;

    @Resource
    private ScheduledTaskCaseMapper scheduledTaskCaseMapper;

    @Resource
    private ScheduledTaskRunMapper scheduledTaskRunMapper;

    @Resource
    private TestPlanMapper testPlanMapper;

    @Resource
    private TestPlanCaseMapper testPlanCaseMapper;

    @Resource
    private TestCaseMapper testCaseMapper;

    @Resource
    private ProjectMapper projectMapper;

    @Resource
    private EnvironmentMapper environmentMapper;

    @Resource
    private ReportMapper reportMapper;

    @Resource
    private ProjectService projectService;

    @Resource
    private ScheduledTaskQuartzSyncService scheduledTaskQuartzSyncService;

    @Resource
    private ScheduledTaskTriggerService scheduledTaskTriggerService;

    // ==================== 查询 ====================

    public List<ScheduledTaskView> listByProject(String projectId, Long userId, String role) {
        assertProjectAccess(projectId, userId, role);
        List<ScheduledTask> tasks = lambdaQuery()
                .eq(ScheduledTask::getProjectId, projectId)
                .eq(ScheduledTask::getDeleted, 0)
                .orderByDesc(ScheduledTask::getUpdatedAt)
                .list();
        return toViews(tasks);
    }

    public List<ScheduledTaskView> listWithAuth(Long userId, String role) {
        LambdaQueryWrapper<ScheduledTask> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(ScheduledTask::getDeleted, 0);
        if (userId != null && !"sysadmin".equals(role)) {
            List<String> projectIds = projectService.getAccessibleProjectIds(userId, role);
            if (projectIds.isEmpty()) {
                return List.of();
            }
            wrapper.in(ScheduledTask::getProjectId, projectIds);
        }
        wrapper.orderByDesc(ScheduledTask::getUpdatedAt);
        return toViews(list(wrapper));
    }

    public ScheduledTaskView getView(String id, Long userId, String role) {
        ScheduledTask task = requireTask(id);
        assertProjectAccess(task.getProjectId(), userId, role);
        return toView(task, loadProjectNames(List.of(task)), loadEnvironmentNames(List.of(task)), loadPlanNames(List.of(task)));
    }

    /**
     * 任务运行历史（最近 limit 条）。
     */
    public List<ScheduledTaskRunView> listRuns(String taskId, int limit, Long userId, String role) {
        ScheduledTask task = requireTask(taskId);
        assertProjectAccess(task.getProjectId(), userId, role);
        int safeLimit = limit <= 0 ? 20 : Math.min(limit, 100);
        List<ScheduledTaskRun> runs = scheduledTaskRunMapper.selectRecentByTaskId(taskId, safeLimit);
        return toRunViews(runs, task.getName());
    }

    /**
     * cron 预览：可读描述 + 未来 N 次触发时间。
     */
    public CronPreviewResponse previewCron(String cronExpression, int count) {
        int safeCount = count <= 0 ? 5 : Math.min(count, 20);
        if (!CronUtils.isValid(cronExpression)) {
            throw new IllegalArgumentException("cron 表达式无效或无法计算下次执行时间: " + cronExpression);
        }
        CronPreviewResponse response = new CronPreviewResponse();
        response.setCronExpression(cronExpression.trim().replaceAll("\\s+", " "));
        response.setDescription(CronUtils.describe(cronExpression));
        response.setNextTimes(CronUtils.nextTimes(cronExpression, safeCount).stream()
                .map(TIME_FORMAT::format)
                .collect(Collectors.toList()));
        return response;
    }

    // ==================== 变更 ====================

    @Transactional(rollbackFor = Exception.class)
    public ScheduledTaskView create(ScheduledTaskRequest request, Long userId, String role) {
        assertProjectAccess(request.getProjectId(), userId, role);
        String targetType = normalizeTargetType(request.getTargetType());
        validateRequest(request, targetType);

        ScheduledTask task = new ScheduledTask();
        task.setProjectId(request.getProjectId());
        applyRequest(task, request, targetType);
        task.setOwnerUserId(userId);
        save(task);

        replaceCases(task.getId(), request.getCaseIds());
        scheduledTaskQuartzSyncService.syncTask(task);
        log.info("[ScheduledTask] Created task {} ({}), cron={}", task.getId(), targetType, task.getCronExpression());
        return getView(task.getId(), userId, role);
    }

    @Transactional(rollbackFor = Exception.class)
    public ScheduledTaskView update(String id, ScheduledTaskRequest request, Long userId, String role) {
        ScheduledTask existing = requireTask(id);
        assertProjectAccess(existing.getProjectId(), userId, role);
        if (request.getProjectId() != null && !request.getProjectId().isBlank()
                && !existing.getProjectId().equals(request.getProjectId())) {
            throw new IllegalArgumentException("定时任务不可跨项目迁移");
        }
        String targetType = normalizeTargetType(request.getTargetType());
        request.setProjectId(existing.getProjectId());
        validateRequest(request, targetType);

        applyRequest(existing, request, targetType);
        updateById(existing);
        replaceCases(id, request.getCaseIds());
        scheduledTaskQuartzSyncService.syncTask(existing);
        log.info("[ScheduledTask] Updated task {}", id);
        return getView(id, userId, role);
    }

    @Transactional(rollbackFor = Exception.class)
    public void delete(String id, Long userId, String role) {
        ScheduledTask task = requireTask(id);
        assertProjectAccess(task.getProjectId(), userId, role);
        scheduledTaskQuartzSyncService.remove(id);
        removeById(id);
        scheduledTaskCaseMapper.delete(new LambdaQueryWrapper<ScheduledTaskCase>()
                .eq(ScheduledTaskCase::getTaskId, id));
        log.info("[ScheduledTask] Deleted task {}", id);
    }

    @Transactional(rollbackFor = Exception.class)
    public ScheduledTaskView toggle(String id, boolean enabled, Long userId, String role) {
        ScheduledTask task = requireTask(id);
        assertProjectAccess(task.getProjectId(), userId, role);
        task.setEnabled(enabled);
        updateById(task);
        scheduledTaskQuartzSyncService.syncTask(task);
        log.info("[ScheduledTask] Task {} {}", id, enabled ? "enabled" : "disabled");
        return getView(id, userId, role);
    }

    /**
     * 立即执行一次（不影响 cron 排期）。
     */
    public ScheduledTaskRunView runNow(String id, Long userId, String role) {
        ScheduledTask task = requireTask(id);
        assertProjectAccess(task.getProjectId(), userId, role);
        ScheduledTaskRun run = scheduledTaskTriggerService.trigger(id, ScheduledTaskTriggerService.SOURCE_MANUAL);
        if (run == null) {
            throw new IllegalStateException("任务已禁用，无法立即执行");
        }
        return toRunViews(List.of(run), task.getName()).get(0);
    }

    // ==================== 内部 ====================

    private ScheduledTask requireTask(String id) {
        ScheduledTask task = getById(id);
        if (task == null) {
            throw new IllegalArgumentException("定时任务不存在: " + id);
        }
        return task;
    }

    private String normalizeTargetType(String targetType) {
        return targetType == null ? "CASE" : targetType.trim().toUpperCase();
    }

    private void applyRequest(ScheduledTask task, ScheduledTaskRequest request, String targetType) {
        task.setName(request.getName().trim());
        task.setDescription(request.getDescription());
        task.setTargetType(targetType);
        task.setPlanId("PLAN".equals(targetType) ? request.getPlanId() : null);
        task.setCronExpression(request.getCronExpression().trim().replaceAll("\\s+", " "));
        task.setEnvironmentId(isBlank(request.getEnvironmentId()) ? null : request.getEnvironmentId().trim());
        task.setEnabled(request.getEnabled() == null ? Boolean.TRUE : request.getEnabled());
    }

    private void validateRequest(ScheduledTaskRequest request, String targetType) {
        if (!CronUtils.isValid(request.getCronExpression())) {
            throw new IllegalArgumentException("cron 表达式无效或无法计算下次执行时间: " + request.getCronExpression());
        }
        if ("PLAN".equals(targetType)) {
            if (isBlank(request.getPlanId())) {
                throw new IllegalArgumentException("计划类定时任务必须选择测试计划");
            }
            TestPlan plan = testPlanMapper.selectById(request.getPlanId());
            if (plan == null) {
                throw new IllegalArgumentException("测试计划不存在或已删除: " + request.getPlanId());
            }
            if (!request.getProjectId().equals(plan.getProjectId())) {
                throw new IllegalArgumentException("测试计划不属于当前项目");
            }
        } else if ("CASE".equals(targetType)) {
            List<String> caseIds = request.getCaseIds();
            if (caseIds == null || caseIds.isEmpty()) {
                throw new IllegalArgumentException("用例集定时任务必须选择至少一条用例");
            }
            Set<String> uniqueIds = new LinkedHashSet<>(caseIds);
            List<TestCase> cases = testCaseMapper.selectBatchIds(uniqueIds);
            if (cases.size() != uniqueIds.size()) {
                throw new IllegalArgumentException("部分用例不存在或已删除");
            }
            for (TestCase testCase : cases) {
                if (!request.getProjectId().equals(testCase.getProjectId())) {
                    throw new IllegalArgumentException("用例必须属于同一项目: " + testCase.getName());
                }
            }
        } else {
            throw new IllegalArgumentException("targetType 必须为 PLAN 或 CASE");
        }

        if (!isBlank(request.getEnvironmentId())) {
            Environment environment = environmentMapper.selectById(request.getEnvironmentId());
            if (environment == null || !request.getProjectId().equals(environment.getProjectId())) {
                throw new IllegalArgumentException("执行环境不存在或不属于当前项目");
            }
        }
    }

    private void replaceCases(String taskId, List<String> caseIds) {
        scheduledTaskCaseMapper.delete(new LambdaQueryWrapper<ScheduledTaskCase>()
                .eq(ScheduledTaskCase::getTaskId, taskId));
        if (caseIds == null || caseIds.isEmpty()) {
            return;
        }
        int order = 0;
        Set<String> seen = new HashSet<>();
        for (String caseId : caseIds) {
            if (caseId == null || !seen.add(caseId)) {
                continue;
            }
            ScheduledTaskCase link = new ScheduledTaskCase();
            link.setTaskId(taskId);
            link.setCaseId(caseId);
            link.setSortOrder(order++);
            scheduledTaskCaseMapper.insert(link);
        }
    }

    private void assertProjectAccess(String projectId, Long userId, String role) {
        if (projectId == null || projectId.isBlank()) {
            throw new IllegalArgumentException("projectId 不能为空");
        }
        if (userId != null && !"sysadmin".equals(role)) {
            List<String> accessibleIds = projectService.getAccessibleProjectIds(userId, role);
            if (!accessibleIds.contains(projectId)) {
                throw new AccessDeniedException("无权访问该项目");
            }
        }
    }

    private List<ScheduledTaskView> toViews(List<ScheduledTask> tasks) {
        if (tasks == null || tasks.isEmpty()) {
            return List.of();
        }
        Map<String, String> projectNames = loadProjectNames(tasks);
        Map<String, String> environmentNames = loadEnvironmentNames(tasks);
        Map<String, String> planNames = loadPlanNames(tasks);
        List<ScheduledTaskView> views = new ArrayList<>(tasks.size());
        for (ScheduledTask task : tasks) {
            views.add(toView(task, projectNames, environmentNames, planNames));
        }
        return views;
    }

    private ScheduledTaskView toView(ScheduledTask task, Map<String, String> projectNames,
                                     Map<String, String> environmentNames, Map<String, String> planNames) {
        ScheduledTaskView view = new ScheduledTaskView();
        BeanUtils.copyProperties(task, view);
        boolean enabled = Boolean.TRUE.equals(task.getEnabled());
        view.setEnabled(enabled);
        view.setCronDescription(CronUtils.describe(task.getCronExpression()));
        view.setProjectName(projectNames.get(task.getProjectId()));
        view.setEnvironmentName(task.getEnvironmentId() == null ? null : environmentNames.get(task.getEnvironmentId()));
        view.setPlanName(task.getPlanId() == null ? null : planNames.get(task.getPlanId()));

        if ("PLAN".equals(task.getTargetType()) && task.getPlanId() != null) {
            view.setCaseCount(testPlanCaseMapper.selectCaseIdsByPlanId(task.getPlanId()).size());
        } else {
            List<String> caseIds = scheduledTaskCaseMapper.selectCaseIdsByTaskId(task.getId());
            view.setCaseCount(caseIds.size());
            view.setCaseIds(caseIds);
            view.setCaseNames(caseNamesOf(caseIds));
        }

        if (enabled) {
            view.setNextFireTimes(CronUtils.nextTimes(task.getCronExpression(), NEXT_FIRE_PREVIEW_COUNT).stream()
                    .map(TIME_FORMAT::format)
                    .collect(Collectors.toList()));
        } else {
            view.setNextFireTimes(List.of());
        }
        return view;
    }

    private List<String> caseNamesOf(List<String> caseIds) {
        if (caseIds.isEmpty()) {
            return List.of();
        }
        Map<String, String> namesById = testCaseMapper.selectBatchIds(caseIds).stream()
                .collect(Collectors.toMap(TestCase::getId, tc -> tc.getName() == null ? "" : tc.getName(), (a, b) -> a));
        List<String> names = new ArrayList<>(caseIds.size());
        for (String caseId : caseIds) {
            names.add(namesById.getOrDefault(caseId, "（已删除用例）"));
        }
        return names;
    }

    private Map<String, String> loadProjectNames(List<ScheduledTask> tasks) {
        Set<String> ids = tasks.stream().map(ScheduledTask::getProjectId).filter(id -> id != null)
                .collect(Collectors.toSet());
        if (ids.isEmpty()) {
            return new HashMap<>();
        }
        return projectMapper.selectBatchIds(ids).stream()
                .collect(Collectors.toMap(Project::getId, p -> p.getName() == null ? "" : p.getName(), (a, b) -> a));
    }

    private Map<String, String> loadEnvironmentNames(List<ScheduledTask> tasks) {
        Set<String> ids = tasks.stream().map(ScheduledTask::getEnvironmentId).filter(id -> id != null)
                .collect(Collectors.toSet());
        if (ids.isEmpty()) {
            return new HashMap<>();
        }
        return environmentMapper.selectBatchIds(ids).stream()
                .collect(Collectors.toMap(Environment::getId, e -> e.getName() == null ? "" : e.getName(), (a, b) -> a));
    }

    private Map<String, String> loadPlanNames(List<ScheduledTask> tasks) {
        Set<String> ids = tasks.stream().map(ScheduledTask::getPlanId).filter(id -> id != null)
                .collect(Collectors.toSet());
        if (ids.isEmpty()) {
            return new HashMap<>();
        }
        return testPlanMapper.selectBatchIds(ids).stream()
                .collect(Collectors.toMap(TestPlan::getId, p -> p.getName() == null ? "" : p.getName(), (a, b) -> a));
    }

    private List<ScheduledTaskRunView> toRunViews(List<ScheduledTaskRun> runs, String taskName) {
        if (runs == null || runs.isEmpty()) {
            return List.of();
        }
        Map<String, String> reportUrls = loadBatchReportUrls(runs);
        List<ScheduledTaskRunView> views = new ArrayList<>(runs.size());
        for (ScheduledTaskRun run : runs) {
            ScheduledTaskRunView view = new ScheduledTaskRunView();
            BeanUtils.copyProperties(run, view);
            view.setTaskName(taskName);
            view.setMergedReportUrl(run.getBatchId() == null ? null : reportUrls.get(run.getBatchId()));
            if (run.getTriggerTime() != null && run.getFinishedAt() != null) {
                view.setDuration(Duration.between(run.getTriggerTime(), run.getFinishedAt()).toMillis());
            }
            views.add(view);
        }
        return views;
    }

    private Map<String, String> loadBatchReportUrls(List<ScheduledTaskRun> runs) {
        Set<String> batchIds = runs.stream().map(ScheduledTaskRun::getBatchId).filter(id -> id != null)
                .collect(Collectors.toSet());
        if (batchIds.isEmpty()) {
            return new HashMap<>();
        }
        List<Report> reports = reportMapper.selectList(new LambdaQueryWrapper<Report>()
                .in(Report::getBatchId, batchIds)
                .eq(Report::getType, "BATCH"));
        Map<String, String> urls = new HashMap<>();
        for (Report report : reports) {
            if (report.getResult() != null) {
                urls.put(report.getBatchId(), report.getResult());
            }
        }
        return urls;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    /**
     * 供首页看板复用的任务名/项目名映射。
     */
    public Map<String, ScheduledTask> tasksByIds(Set<String> ids) {
        if (ids == null || ids.isEmpty()) {
            return new HashMap<>();
        }
        return listByIds(ids).stream().collect(Collectors.toMap(ScheduledTask::getId, t -> t, (a, b) -> a));
    }

    public Map<String, String> projectNamesOf(Set<String> projectIds) {
        if (projectIds == null || projectIds.isEmpty()) {
            return new HashMap<>();
        }
        return projectMapper.selectBatchIds(projectIds).stream()
                .collect(Collectors.toMap(Project::getId, p -> p.getName() == null ? "" : p.getName(), (a, b) -> a));
    }

    public LocalDateTime nextFireTimeOf(String taskId) {
        return scheduledTaskQuartzSyncService.nextFireTime(taskId);
    }
}
