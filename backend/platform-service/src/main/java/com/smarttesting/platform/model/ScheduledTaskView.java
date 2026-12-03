package com.smarttesting.platform.model;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

@Data
@Schema(description = "定时任务视图（列表/详情）")
public class ScheduledTaskView {

    @Schema(description = "任务ID")
    private String id;

    @Schema(description = "所属项目ID")
    private String projectId;

    @Schema(description = "所属项目名称")
    private String projectName;

    @Schema(description = "任务名称")
    private String name;

    @Schema(description = "任务描述")
    private String description;

    @Schema(description = "执行对象: PLAN/CASE")
    private String targetType;

    @Schema(description = "计划ID（PLAN 类型）")
    private String planId;

    @Schema(description = "计划名称（PLAN 类型）")
    private String planName;

    @Schema(description = "用例数（CASE 类型为快照数量，PLAN 类型为计划内用例数）")
    private Integer caseCount;

    @Schema(description = "用例名称列表（CASE 类型，最多 200 条）")
    private List<String> caseNames;

    @Schema(description = "用例ID快照（CASE 类型，按执行顺序）")
    private List<String> caseIds;

    @Schema(description = "cron 表达式")
    private String cronExpression;

    @Schema(description = "cron 可读描述")
    private String cronDescription;

    @Schema(description = "执行环境ID")
    private String environmentId;

    @Schema(description = "执行环境名称")
    private String environmentName;

    @Schema(description = "是否启用")
    private Boolean enabled;

    @Schema(description = "上次触发时间")
    private LocalDateTime lastRunAt;

    @Schema(description = "上次运行状态")
    private String lastRunStatus;

    @Schema(description = "上次运行批次ID")
    private String lastBatchId;

    @Schema(description = "上次因重叠被跳过的时间")
    private LocalDateTime lastSkippedAt;

    @Schema(description = "上次失败原因摘要")
    private String lastError;

    @Schema(description = "未来 3 次执行时间（禁用时为空）")
    private List<String> nextFireTimes;

    @Schema(description = "创建时间")
    private LocalDateTime createdAt;

    @Schema(description = "更新时间")
    private LocalDateTime updatedAt;
}
