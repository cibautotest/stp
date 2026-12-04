package com.smarttesting.platform.model;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Data
@Schema(description = "首页定时任务看板数据")
public class ScheduledTaskOverview {

    @Schema(description = "执行中的定时任务")
    private List<RunningTask> running = new ArrayList<>();

    @Schema(description = "待执行（最近 3 条）")
    private List<UpcomingTask> upcoming = new ArrayList<>();

    @Schema(description = "最近 24 小时失败/跳过（最多 3 条）")
    private List<RecentFailure> recentFailed = new ArrayList<>();

    @Data
    @Schema(description = "执行中的定时任务")
    public static class RunningTask {
        private String runId;
        private String taskId;
        private String taskName;
        private String targetType;
        private String projectId;
        private String projectName;
        private String batchId;
        private String triggerSource;
        private Integer total;
        private Integer success;
        private Integer failed;
        private Integer runningCount;
        private LocalDateTime triggerTime;
        private Long elapsedSeconds;
    }

    @Data
    @Schema(description = "待执行的定时任务")
    public static class UpcomingTask {
        private String taskId;
        private String taskName;
        private String targetType;
        private String projectName;
        private String cronDescription;
        private LocalDateTime nextFireTime;
    }

    @Data
    @Schema(description = "最近失败/跳过的运行实例")
    public static class RecentFailure {
        private String runId;
        private String taskId;
        private String taskName;
        private String batchId;
        private String status;
        private String message;
        private LocalDateTime triggerTime;
    }
}
