package com.smarttesting.platform.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/** 执行作业内的用例项：保存平台组装好的完整执行请求 */
@Data
@Schema(description = "执行作业内的用例项")
@TableName("execution_job_items")
public class ExecutionJobItem {

    @TableId(type = IdType.AUTO)
    @Schema(description = "主键")
    private Long id;

    @Schema(description = "作业ID")
    private String jobId;

    @Schema(description = "作业内顺序（从 1 开始）")
    private Integer seq;

    @Schema(description = "平台预生成的执行ID")
    private String executionId;

    @Schema(description = "下发执行引擎的完整请求（JSON）")
    private String requestJson;
}
