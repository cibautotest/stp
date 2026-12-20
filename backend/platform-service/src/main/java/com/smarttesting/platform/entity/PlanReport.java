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
 * 测试计划报告实体：一次测试计划执行的汇总报告
 */
@Data
@Schema(description = "测试计划报告")
@TableName("plan_reports")
public class PlanReport {

    @TableId(type = IdType.AUTO)
    @Schema(description = "计划报告ID")
    private Long id;

    @Schema(description = "测试计划ID")
    private String planId;

    @Schema(description = "计划名称快照")
    private String planName;

    @Schema(description = "批次ID")
    private String batchId;

    @Schema(description = "计划报告名称")
    private String name;

    @Schema(description = "所属项目ID")
    private String projectId;

    @Schema(description = "执行环境ID（空=跟随用例环境）")
    private String environmentId;

    @Schema(description = "本次计划执行配置快照 JSON（空=沿用各用例自身配置）")
    private String executionConfig;

    @TableField(exist = false)
    @Schema(description = "执行配置是否来自计划当前配置（历史报告未保存快照时的兜底）")
    private Boolean executionConfigLegacy;

    @Schema(description = "执行人用户ID")
    private Long userId;

    @Schema(description = "执行方式: manual/scheduled")
    private String triggerType;

    @Schema(description = "状态: running/completed/cancel")
    private String status;

    @Schema(description = "开始时间")
    private LocalDateTime startedAt;

    @Schema(description = "结束时间")
    private LocalDateTime finishedAt;

    @Schema(description = "耗时（毫秒）")
    private Long duration;

    @Schema(description = "用例总数")
    private Integer totalCases;

    @Schema(description = "成功数")
    private Integer successCount;

    @Schema(description = "失败数")
    private Integer failedCount;

    @Schema(description = "取消数")
    private Integer cancelCount;

    @Schema(description = "合并报告文件标识")
    private String mergedReportPath;

    @Schema(description = "合并报告访问地址")
    private String result;

    @TableField(fill = FieldFill.INSERT)
    @Schema(description = "创建时间")
    private LocalDateTime createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    @Schema(description = "更新时间")
    private LocalDateTime updatedAt;

    @TableField(exist = false)
    @Schema(description = "执行环境名称")
    private String environmentName;

    @TableField(exist = false)
    @Schema(description = "执行人展示名")
    private String userName;

    @TableField(exist = false)
    @Schema(description = "成功率（成功数 / 用例总数，0~1）")
    private Double successRate;
}
