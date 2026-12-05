package com.smarttesting.platform.model;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import javax.validation.constraints.NotBlank;
import javax.validation.constraints.Size;

/**
 * NLP 优化请求。三个入口共用一个接口，只用 mode 区分：
 * full = 步骤优化 + 参数化（创建页「AI 优化」、详情页「AI 优化」）；rewrite = 仅步骤优化（创建页「创建」）。
 */
@Data
@Schema(description = "NLP optimization request")
public class NlpOptimizeRequest {

    @NotBlank(message = "nlp is required")
    @Size(max = 20000, message = "nlp length must be at most 20000")
    @Schema(description = "Natural-language test steps", requiredMode = Schema.RequiredMode.REQUIRED, maxLength = 20000)
    private String nlp;

    @Size(max = 64, message = "projectId length must be at most 64")
    @Schema(description = "Project ID (required to resolve the environment)", maxLength = 64)
    private String projectId;

    @Size(max = 64, message = "environmentId length must be at most 64")
    @Schema(description = "Environment ID used for parameterization; empty = no parameterization", maxLength = 64)
    private String environmentId;

    @Size(max = 16, message = "mode length must be at most 16")
    @Schema(description = "full (steps + parameterization, default) / rewrite (steps only)", allowableValues = {"full", "rewrite"}, maxLength = 16)
    private String mode;

    @Size(max = 16, message = "source length must be at most 16")
    @Schema(description = "Entry point: create (创建页) / detail (用例详情)，仅用于统计", allowableValues = {"create", "detail"}, maxLength = 16)
    private String source;
}
