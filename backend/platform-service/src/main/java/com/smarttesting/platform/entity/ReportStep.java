package com.smarttesting.platform.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 报告步骤执行记录（执行记录页签数据源）
 */
@Data
@Schema(description = "报告步骤执行记录")
@TableName("report_step")
public class ReportStep {

    @TableId(type = IdType.AUTO)
    @Schema(description = "主键ID")
    private Long id;

    @Schema(description = "所属报告ID")
    private Long reportId;

    @Schema(description = "执行ID")
    private String executionId;

    @Schema(description = "步骤序号（从 1 开始）")
    private Integer stepIndex;

    @Schema(description = "步骤文案")
    private String label;

    @Schema(description = "阶段: login/business")
    private String phase;

    @Schema(description = "状态: pending/success/error")
    private String status;

    @Schema(description = "步骤耗时（毫秒）")
    private Long durationMs;

    @Schema(description = "失败原因")
    private String errorMessage;

    @Schema(description = "截图相对路径")
    private String screenshotPath;

    @Schema(description = "截图更新时间")
    private LocalDateTime screenshotUpdatedAt;

    @Schema(description = "步骤开始时间")
    private LocalDateTime startedAt;

    @Schema(description = "步骤结束时间")
    private LocalDateTime finishedAt;

    @TableField(fill = FieldFill.INSERT)
    @Schema(description = "创建时间")
    private LocalDateTime createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    @Schema(description = "更新时间")
    private LocalDateTime updatedAt;
}
