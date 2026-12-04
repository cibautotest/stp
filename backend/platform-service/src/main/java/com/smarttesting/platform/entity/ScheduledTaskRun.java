package com.smarttesting.platform.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 定时任务运行实例（每次触发一行）
 */
@Data
@Schema(description = "定时任务运行实例")
@TableName("scheduled_task_run")
public class ScheduledTaskRun {

    @TableId(type = IdType.ASSIGN_ID)
    @Schema(description = "运行实例ID")
    private String id;

    @Schema(description = "定时任务ID")
    private String taskId;

    @Schema(description = "本次批次ID")
    private String batchId;

    @Schema(description = "触发来源: CRON/MANUAL")
    private String triggerSource;

    @Schema(description = "状态: RUNNING/SUCCESS/FAILED/SKIPPED/NO_CASES")
    private String status;

    @Schema(description = "本次计划执行用例数")
    private Integer totalCases;

    @Schema(description = "成功数")
    private Integer successCount;

    @Schema(description = "失败数")
    private Integer failedCount;

    @Schema(description = "触发时间")
    private LocalDateTime triggerTime;

    @Schema(description = "结束时间")
    private LocalDateTime finishedAt;

    @Schema(description = "失败/跳过/剔除说明")
    private String errorMessage;
}
