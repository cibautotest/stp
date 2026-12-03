package com.smarttesting.platform.model;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@Schema(description = "定时任务运行实例视图")
public class ScheduledTaskRunView {

    @Schema(description = "运行实例ID")
    private String id;

    @Schema(description = "任务ID")
    private String taskId;

    @Schema(description = "任务名称")
    private String taskName;

    @Schema(description = "批次ID")
    private String batchId;

    @Schema(description = "触发来源: CRON/MANUAL")
    private String triggerSource;

    @Schema(description = "状态: RUNNING/SUCCESS/FAILED/SKIPPED/NO_CASES")
    private String status;

    @Schema(description = "计划执行用例数")
    private Integer totalCases;

    @Schema(description = "成功数")
    private Integer successCount;

    @Schema(description = "失败数")
    private Integer failedCount;

    @Schema(description = "触发时间")
    private LocalDateTime triggerTime;

    @Schema(description = "结束时间")
    private LocalDateTime finishedAt;

    @Schema(description = "耗时（毫秒）")
    private Long duration;

    @Schema(description = "失败/跳过/剔除说明")
    private String errorMessage;

    @Schema(description = "批次合并报告地址")
    private String mergedReportUrl;
}
