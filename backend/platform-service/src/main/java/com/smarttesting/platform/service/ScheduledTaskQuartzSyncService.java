package com.smarttesting.platform.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.smarttesting.platform.entity.ScheduledTask;
import com.smarttesting.platform.job.ScheduledTaskJob;
import com.smarttesting.platform.mapper.ScheduledTaskMapper;
import com.smarttesting.platform.util.CronUtils;
import org.quartz.CronScheduleBuilder;
import org.quartz.CronTrigger;
import org.quartz.JobBuilder;
import org.quartz.JobDetail;
import org.quartz.JobKey;
import org.quartz.Scheduler;
import org.quartz.Trigger;
import org.quartz.TriggerBuilder;
import org.quartz.TriggerKey;
import org.quartz.impl.matchers.GroupMatcher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 定时任务与 Quartz 的同步：
 * - scheduled_tasks 是任务定义唯一事实源，Quartz 只承载运行态（下次触发时间、触发器状态）；
 * - 增删改任务/启停时同步触发器；应用启动后做一次全量对齐，清理孤儿触发器。
 */
@Service
public class ScheduledTaskQuartzSyncService {

    private static final Logger log = LoggerFactory.getLogger(ScheduledTaskQuartzSyncService.class);

    /** 所有定时任务共用同一个 trigger/job 分组 */
    public static final String GROUP = "scheduled-task";

    private static final String JOB_PREFIX = "task_";
    private static final String TRIGGER_PREFIX = "trigger_";

    @Resource
    private Scheduler scheduler;

    @Resource
    private ScheduledTaskMapper scheduledTaskMapper;

    /**
     * 启动对齐：启用任务补注册/纠偏，禁用或已删除任务清触发器。
     */
    @EventListener(ApplicationReadyEvent.class)
    public void reconcileOnStartup() {
        try {
            reconcileAll();
        } catch (Exception e) {
            log.error("[ScheduledTask] Quartz startup reconcile failed", e);
        }
    }

    public void reconcileAll() {
        List<ScheduledTask> tasks = scheduledTaskMapper.selectList(
                new LambdaQueryWrapper<ScheduledTask>().eq(ScheduledTask::getDeleted, 0));
        Set<String> enabledTaskIds = new HashSet<>();
        for (ScheduledTask task : tasks) {
            if (Boolean.TRUE.equals(task.getEnabled())) {
                if (CronUtils.isValid(task.getCronExpression())) {
                    register(task);
                    enabledTaskIds.add(task.getId());
                } else {
                    log.warn("[ScheduledTask] Task {} has invalid cron {}, skipped", task.getId(), task.getCronExpression());
                }
            } else {
                remove(task.getId());
            }
        }

        try {
            for (TriggerKey triggerKey : scheduler.getTriggerKeys(GroupMatcher.triggerGroupEquals(GROUP))) {
                String name = triggerKey.getName();
                String taskId = name.startsWith(TRIGGER_PREFIX) ? name.substring(TRIGGER_PREFIX.length()) : name;
                if (!enabledTaskIds.contains(taskId)) {
                    scheduler.unscheduleJob(triggerKey);
                    scheduler.deleteJob(JobKey.jobKey(JOB_PREFIX + taskId, GROUP));
                    log.info("[ScheduledTask] Removed orphan trigger {} on startup", name);
                }
            }
        } catch (Exception e) {
            log.error("[ScheduledTask] Failed to clean orphan triggers", e);
        }
        log.info("[ScheduledTask] Quartz reconcile done, {} enabled task(s)", enabledTaskIds.size());
    }

    /**
     * 按任务当前状态同步触发器：启用 → 注册/纠正；禁用 → 移除。
     */
    public void syncTask(ScheduledTask task) {
        if (task == null) {
            return;
        }
        if (!Boolean.TRUE.equals(task.getEnabled())) {
            remove(task.getId());
            return;
        }
        if (!CronUtils.isValid(task.getCronExpression())) {
            log.warn("[ScheduledTask] Task {} cron invalid, not scheduled: {}", task.getId(), task.getCronExpression());
            return;
        }
        register(task);
    }

    /**
     * 注册或纠正触发器（cron 变更走 rescheduleJob）。
     */
    public void register(ScheduledTask task) {
        String taskId = task.getId();
        JobKey jobKey = JobKey.jobKey(JOB_PREFIX + taskId, GROUP);
        TriggerKey triggerKey = TriggerKey.triggerKey(TRIGGER_PREFIX + taskId, GROUP);
        try {
            JobDetail jobDetail = JobBuilder.newJob(ScheduledTaskJob.class)
                    .withIdentity(jobKey)
                    .withDescription(task.getName())
                    .usingJobData("taskId", taskId)
                    .storeDurably(true)
                    .build();
            CronTrigger trigger = TriggerBuilder.newTrigger()
                    .withIdentity(triggerKey)
                    .forJob(jobKey)
                    .withDescription(task.getName())
                    .withSchedule(CronScheduleBuilder
                            .cronSchedule(CronUtils.toQuartzExpression(task.getCronExpression()))
                            .withMisfireHandlingInstructionDoNothing())
                    .build();

            if (!scheduler.checkExists(jobKey)) {
                scheduler.addJob(jobDetail, true);
            }
            if (scheduler.checkExists(triggerKey)) {
                scheduler.rescheduleJob(triggerKey, trigger);
                log.info("[ScheduledTask] Rescheduled task {} with cron {}", taskId, task.getCronExpression());
            } else {
                scheduler.scheduleJob(trigger);
                log.info("[ScheduledTask] Scheduled task {} with cron {}", taskId, task.getCronExpression());
            }
        } catch (Exception e) {
            log.error("[ScheduledTask] Failed to schedule task {}", taskId, e);
        }
    }

    /**
     * 移除触发器与 Job（禁用/删除时调用）。
     */
    public void remove(String taskId) {
        if (taskId == null) {
            return;
        }
        TriggerKey triggerKey = TriggerKey.triggerKey(TRIGGER_PREFIX + taskId, GROUP);
        JobKey jobKey = JobKey.jobKey(JOB_PREFIX + taskId, GROUP);
        try {
            if (scheduler.checkExists(triggerKey)) {
                scheduler.unscheduleJob(triggerKey);
            }
            if (scheduler.checkExists(jobKey)) {
                scheduler.deleteJob(jobKey);
            }
        } catch (Exception e) {
            log.warn("[ScheduledTask] Failed to remove trigger for task {}: {}", taskId, e.getMessage());
        }
    }

    /**
     * 任务的下一次触发时间（禁用 / 无触发器 / 触发完毕返回 null）。
     */
    public LocalDateTime nextFireTime(String taskId) {
        try {
            Trigger trigger = scheduler.getTrigger(TriggerKey.triggerKey(TRIGGER_PREFIX + taskId, GROUP));
            if (trigger == null) {
                return null;
            }
            Trigger.TriggerState state = scheduler.getTriggerState(trigger.getKey());
            if (state == Trigger.TriggerState.PAUSED
                    || state == Trigger.TriggerState.COMPLETE
                    || state == Trigger.TriggerState.ERROR) {
                return null;
            }
            Date next = trigger.getNextFireTime();
            return next == null ? null : LocalDateTime.ofInstant(next.toInstant(), ZoneId.systemDefault());
        } catch (Exception e) {
            log.debug("[ScheduledTask] Failed to read next fire time for task {}: {}", taskId, e.getMessage());
            return null;
        }
    }

    /**
     * 纯计算：cron 的未来 N 次触发时间（供前端预览，不依赖触发器）。
     */
    public List<LocalDateTime> previewNextTimes(String fiveFieldCron, int count) {
        return new ArrayList<>(CronUtils.nextTimes(fiveFieldCron, count));
    }
}
