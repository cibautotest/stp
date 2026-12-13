package com.smarttesting.platform.model;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import javax.validation.constraints.NotBlank;
import javax.validation.constraints.Pattern;
import javax.validation.constraints.Size;

/**
 * 用户对一次 AI 优化结果的处置：apply（应用到用例）/ discard（放弃）。
 * 采纳的步骤数由后端拿 finalNlp 与优化结果比对得出，前端只上报最终文本。
 */
@Data
@Schema(description = "Adoption report for one optimization run")
public class NlpOptimizeAdoptionRequest {

    @NotBlank(message = "action is required")
    @Pattern(regexp = "apply|discard", message = "action must be apply / discard")
    @Schema(description = "apply / discard", requiredMode = Schema.RequiredMode.REQUIRED, allowableValues = {"apply", "discard"})
    private String action;

    @Size(max = 64, message = "caseId length must be at most 64")
    @Schema(description = "Case the optimized steps were applied to", maxLength = 64)
    private String caseId;

    @Size(max = 20000, message = "finalNlp length must be at most 20000")
    @Schema(description = "Final step text after the user's edits (required for apply)", maxLength = 20000)
    private String finalNlp;
}
