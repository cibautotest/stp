package com.smarttesting.platform.service;

import com.smarttesting.platform.entity.ScheduledTask;
import com.smarttesting.platform.entity.ScheduledTaskRun;
import com.smarttesting.platform.mapper.ScheduledTaskRunMapper;
import com.smarttesting.platform.model.BatchProgressResponse;
import com.smarttesting.platform.model.ScheduledTaskOverview;
import com.smarttesting.platform.util.CronUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 首页「执行中的定时任务」看板数据聚合。
 */
@Service
public class ScheduledTaskOverviewService {

    private static final Logger log = LoggerFactory.getLogger(ScheduledTaskOverviewService.class);

    private static final int RUNNING_LIMIT = 20;
    private static final int UPCOMING_LIMIT = 3;
    private static final int RECENT_FAILED_LIMIT = 3;

    @Resource
    private ScheduledTaskRunMapper scheduledTaskRunMapper;

    @Resource
    private ScheduledTaskService scheduledTaskService;

    @Resource
    private BatchExecutionService batchExecutionService;

    @Resource
    private ProjectService projectService;

    public ScheduledTaskOverview overview(Long userId, String role) {
        ScheduledTaskOverview overview = new ScheduledTaskOverview();
        Set<String> allowedProjects = allowedProjectIds(userId, role);

        List<ScheduledTask> tasks = scheduledTaskService.list();
        Map<String, ScheduledTask> taskById = tasks.stream()
                .collect(Collectors.toMap(ScheduledTask::getId, t -> t, (a, b) -> a));
        Map<String, String> projectNames = scheduledTaskService.projectNamesOf(
                tasks.stream().map(ScheduledTask::getProjectId).collect(Collectors.toSet()));

        fillRunning(overview, taskById, projectNames, allowedProjects);
        fillUpcoming(overview, tasks, projectNames, allowedProjects);
        fillRecentFailed(overview, taskById, allowedProjects);
        return overview;
    }

    private void fillRunning(ScheduledTaskOverview overview, Map<String, ScheduledTask> taskById,
                             Map<String, String> projectNames, Set<String> allowedProjects) {
        LocalDateTime now = LocalDateTime.now();
        for (ScheduledTaskRun run : scheduledTaskRunMapper.selectAllRunning(RUNNING_LIMIT)) {
            ScheduledTask task = taskById.get(run.getTaskId());
            if (task == null || !allowed(task, allowedProjects)) {
                continue;
            }
            ScheduledTaskOverview.RunningTask item = new ScheduledTaskOverview.RunningTask();
            item.setRunId(run.getId());
            item.setTaskId(task.getId());
            item.setTaskName(task.getName());
            item.setTargetType(task.getTargetType());
            item.setProjectId(task.getProjectId());
            item.setProjectName(projectNames.get(task.getProjectId()));
            item.setBatchId(run.getBatchId());
            item.setTriggerSource(run.getTriggerSource());
            item.setTriggerTime(run.getTriggerTime());
            item.setElapsedSeconds(run.getTriggerTime() == null ? 0L
                    : Duration.between(run.getTriggerTime(), now).getSeconds());

            int total = run.getTotalCases() == null ? 0 : run.getTotalCases();
            int success = run.getSuccessCount() == null ? 0 : run.getSuccessCount();
            int failed = run.getFailedCount() == null ? 0 : run.getFailedCount();
            int running = total;
            if (run.getBatchId() != null) {
                try {
                    BatchProgressResponse progress = batchExecutionService.getBatchProgress(run.getBatchId());
                    if (progress != null && progress.getTotal() != null && progress.getTotal() > 0) {
                        total = progress.getTotal();
                        success = progress.getSuccess();
                        failed = progress.getFailed();
                        running = progress.getRunning();
                    }
                } catch (Exception e) {
                    log.debug("[ScheduledTask] Read progress of batch {} failed: {}", run.getBatchId(), e.getMessage());
                }
            }
            item.setTotal(total);
            item.setSuccess(success);
            item.setFailed(failed);
            item.setRunningCount(Math.max(running, 0));
            overview.getRunning().add(item);
        }
    }

    private void fillUpcoming(ScheduledTaskOverview overview, List<ScheduledTask> tasks,
                              Map<String, String> projectNames, Set<String> allowedProjects) {
        List<ScheduledTaskOverview.UpcomingTask> upcoming = new ArrayList<>();
        for (ScheduledTask task : tasks) {
            if (!Boolean.TRUE.equals(task.getEnabled()) || !allowed(task, allowedProjects)) {
                continue;
            }
            LocalDateTime next;
            try {
                next = scheduledTaskService.nextFireTimeOf(task.getId());
            } catch (Exception e) {
                next = null;
            }
            if (next == null) {
                continue;
            }
            ScheduledTaskOverview.UpcomingTask item = new ScheduledTaskOverview.UpcomingTask();
            item.setTaskId(task.getId());
            item.setTaskName(task.getName());
            item.setTargetType(task.getTargetType());
            item.setProjectName(projectNames.get(task.getProjectId()));
            item.setCronDescription(CronUtils.describe(task.getCronExpression()));
            item.setNextFireTime(next);
            upcoming.add(item);
        }
        upcoming.sort(Comparator.comparing(ScheduledTaskOverview.UpcomingTask::getNextFireTime));
        overview.getUpcoming().addAll(upcoming.stream().limit(UPCOMING_LIMIT).collect(Collectors.toList()));
    }

    private void fillRecentFailed(ScheduledTaskOverview overview, Map<String, ScheduledTask> taskById,
                                  Set<String> allowedProjects) {
        List<ScheduledTaskRun> runs = scheduledTaskRunMapper.selectRecentFailed(LocalDateTime.now().minusHours(24), 20);
        for (ScheduledTaskRun run : runs) {
            ScheduledTask task = taskById.get(run.getTaskId());
            if (task == null || !allowed(task, allowedProjects)) {
                continue;
            }
            ScheduledTaskOverview.RecentFailure item = new ScheduledTaskOverview.RecentFailure();
            item.setRunId(run.getId());
            item.setTaskId(task.getId());
            item.setTaskName(task.getName());
            item.setBatchId(run.getBatchId());
            item.setStatus(run.getStatus());
            item.setMessage(run.getErrorMessage());
            item.setTriggerTime(run.getTriggerTime());
            overview.getRecentFailed().add(item);
            if (overview.getRecentFailed().size() >= RECENT_FAILED_LIMIT) {
                break;
            }
        }
    }

    private Set<String> allowedProjectIds(Long userId, String role) {
        if (userId == null || "sysadmin".equals(role)) {
            return null;
        }
        List<String> ids = projectService.getAccessibleProjectIds(userId, role);
        return ids == null ? new HashSet<>() : new HashSet<>(ids);
    }

    private boolean allowed(ScheduledTask task, Set<String> allowedProjects) {
        return allowedProjects == null || allowedProjects.contains(task.getProjectId());
    }
}
