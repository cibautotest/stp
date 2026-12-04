package com.smarttesting.platform.job;

import com.smarttesting.platform.config.SpringContextHolder;
import com.smarttesting.platform.service.ScheduledTaskTriggerService;
import org.quartz.Job;
import org.quartz.JobExecutionContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 定时任务触发入口（Quartz Job）。
 *
 * 真正的业务动作全部委托给 {@link ScheduledTaskTriggerService}：
 * 这里只负责取 taskId 并把触发来源标记为 CRON。
 */
public class ScheduledTaskJob implements Job {

    private static final Logger log = LoggerFactory.getLogger(ScheduledTaskJob.class);

    @Override
    public void execute(JobExecutionContext context) {
        String taskId = context.getMergedJobDataMap().getString("taskId");
        if (taskId == null || taskId.isBlank()) {
            log.warn("[ScheduledTaskJob] Trigger without taskId, skipped: {}", context.getTrigger().getKey());
            return;
        }
        try {
            SpringContextHolder.getBean(ScheduledTaskTriggerService.class).trigger(taskId, "CRON");
        } catch (Exception e) {
            // Quartz 会把异常抛给调度器并计入失败，这里记录完整上下文便于排障
            log.error("[ScheduledTaskJob] Trigger failed for task {}", taskId, e);
            throw new RuntimeException("scheduled task trigger failed: " + taskId, e);
        }
    }
}
