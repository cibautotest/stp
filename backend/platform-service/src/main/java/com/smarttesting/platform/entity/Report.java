package com.smarttesting.platform.entity;

import com.baomidou.mybatisplus.annotation.*;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 测试报告实体
 */
@Data
@Schema(description = "测试报告")
@TableName("reports")
public class Report {

    @TableId(type = IdType.AUTO)
    @Schema(description = "报告ID")
    private Long id;

    @Schema(description = "关联用例ID")
    private String caseId;

    @Schema(description = "批次ID（批量执行关联）")
    private String batchId;

    @Schema(description = "执行记录ID（幂等去重键）")
    private String executionId;

    @Schema(description = "报告类型: SINGLE/BATCH/LEGACY_BATCH")
    private String type;

    @Schema(description = "报告名称")
    private String name;

    @Schema(description = "所属项目ID")
    private String projectId;

    @Schema(description = "执行人用户ID（定时任务取任务负责人）")
    private Long userId;

    @Schema(description = "执行方式: manual/scheduled")
    private String triggerType;

    @Schema(description = "执行环境ID快照")
    private String environmentId;

    @Schema(description = "开始执行时间")
    private LocalDateTime startedAt;

    @Schema(description = "结束时间")
    private LocalDateTime finishedAt;

    @Schema(description = "所属测试计划报告ID（计划内用例报告）")
    private Long planReportId;

    @Schema(description = "所属用例目录ID")
    private String directoryId;

    @TableField(exist = false)
    @Schema(description = "所属项目名称")
    private String projectName;

    @TableField(exist = false)
    @Schema(description = "执行所用环境名称；环境已删除时为 null，前端显示（已删除）")
    private String environmentName;

    @TableField(exist = false)
    @Schema(description = "执行人展示名（displayName 优先，其次 username）")
    private String userName;

    @Schema(description = "执行状态: pending/starting/running/success/error/cancel", example = "success")
    private String status;

    @Schema(description = "执行耗时（毫秒）")
    private Long duration;

    @Schema(description = "NLP 指令")
    private String nlp;

    @Schema(description = "目标 URL")
    private String url;

    @Schema(description = "YAML 流程")
    private String yamlFlow;

    @Schema(description = "本次执行生效的执行配置快照 JSON（报告概览展示）")
    private String executionConfig;

    @TableField(exist = false)
    @Schema(description = "关联用例名称（查询时补充，用例已删除时为空）")
    private String caseName;

    @TableField(exist = false)
    @Schema(description = "执行配置是否来自关联用例/计划当前配置（历史报告未保存快照时的兜底）")
    private Boolean executionConfigLegacy;

    @Schema(description = "执行结果")
    private String result;

    @Schema(description = "错误信息")
    private String error;

    @Schema(description = "执行日志")
    private String logs;

    @Schema(description = "合并报告文件路径（BATCH类型）")
    private String mergedReportPath;

    @TableField(fill = FieldFill.INSERT)
    @Schema(description = "创建时间")
    private LocalDateTime createdAt;
}
