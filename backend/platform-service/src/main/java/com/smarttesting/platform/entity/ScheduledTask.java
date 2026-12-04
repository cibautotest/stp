package com.smarttesting.platform.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 定时任务定义实体
 */
@Data
@Schema(description = "定时任务")
@TableName("scheduled_tasks")
public class ScheduledTask {

    @TableId(type = IdType.ASSIGN_ID)
    @Schema(description = "任务ID")
    private String id;

    @Schema(description = "所属项目ID")
    private String projectId;

    @Schema(description = "任务名称")
    private String name;

    @Schema(description = "任务描述")
    private String description;

    @Schema(description = "执行对象: PLAN(测试计划)/CASE(用例集)")
    private String targetType;

    @Schema(description = "targetType=PLAN 时的计划ID")
    private String planId;

    @Schema(description = "cron 表达式(5段: 分 时 日 月 周)")
    private String cronExpression;

    @Schema(description = "执行环境ID(空=跟随用例/项目当前环境)")
    private String environmentId;

    @Schema(description = "创建者用户ID")
    private Long ownerUserId;

    @Schema(description = "是否启用")
    private Boolean enabled;

    @Schema(description = "上次触发时间")
    private LocalDateTime lastRunAt;

    @Schema(description = "上次运行状态: RUNNING/SUCCESS/FAILED/SKIPPED/NO_CASES")
    private String lastRunStatus;

    @Schema(description = "上次运行批次ID")
    private String lastBatchId;

    @Schema(description = "上次因重叠被跳过的时间")
    private LocalDateTime lastSkippedAt;

    @Schema(description = "上次失败原因摘要")
    private String lastError;

    @TableField(fill = FieldFill.INSERT)
    @Schema(description = "创建时间")
    private LocalDateTime createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    @Schema(description = "更新时间")
    private LocalDateTime updatedAt;

    @TableLogic
    @Schema(description = "逻辑删除标记", hidden = true)
    private Integer deleted;
}
