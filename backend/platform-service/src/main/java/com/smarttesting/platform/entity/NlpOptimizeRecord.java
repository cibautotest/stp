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
 * 一次 NLP 优化（AI 优化成功返回即记录），用户应用 / 放弃后回填采纳情况，用于统计 AI 优化采纳率。
 */
@Data
@TableName("nlp_optimize_record")
@Schema(description = "One NLP optimization run and whether its result was adopted")
public class NlpOptimizeRecord {

    public static final String STATUS_SHOWN = "shown";
    public static final String STATUS_APPLIED = "applied";
    public static final String STATUS_DISCARDED = "discarded";

    @TableId(type = IdType.ASSIGN_ID)
    @Schema(description = "Optimization record id")
    private String id;

    @Schema(description = "User who ran the optimization")
    private String userId;

    @Schema(description = "Project the case belongs to")
    private String projectId;

    @Schema(description = "Case the result was applied to (known after creation on the create page)")
    private String caseId;

    @Schema(description = "Entry point: create / detail")
    private String source;

    @Schema(description = "full / rewrite")
    private String mode;

    @Schema(description = "shown / applied / discarded")
    private String status;

    @Schema(description = "Number of steps produced by the optimization")
    private Integer aiStepCount;

    @Schema(description = "Steps kept unchanged when applied; null until applied")
    private Integer adoptedStepCount;

    @Schema(description = "Optimized step text, one step per line")
    private String originalNlp;

    @Schema(description = "Final step text at apply time")
    private String finalNlp;

    @Schema(description = "Optimization duration in milliseconds")
    private Integer durationMs;

    @TableField(fill = FieldFill.INSERT)
    @Schema(description = "Created time")
    private LocalDateTime createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    @Schema(description = "Updated time")
    private LocalDateTime updatedAt;

    @TableLogic
    @Schema(description = "Logic deleted flag", hidden = true)
    private Integer deleted;
}
