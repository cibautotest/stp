package com.smarttesting.platform.model;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import javax.validation.Valid;
import javax.validation.constraints.NotBlank;
import javax.validation.constraints.Pattern;
import javax.validation.constraints.Size;
import java.util.List;

/**
 * POST /api/platform/parameterize/apply 请求：按勾选的映射把 NLP（与 YAML）中的原文片段替换为 ${variable}。纯函数，不查库、不调 AI。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "NLP parameterization apply request")
public class ParameterizeApplyRequest {

    @NotBlank(message = "nlp is required")
    @Size(max = 20000, message = "nlp length must be at most 20000")
    @Schema(description = "Business NLP text", requiredMode = Schema.RequiredMode.REQUIRED, maxLength = 20000)
    private String nlp;

    @Size(max = 200000, message = "yamlScript length must be at most 200000")
    @Schema(description = "YAML script to apply the same mappings to (optional)", maxLength = 200000)
    private String yamlScript;

    @Valid
    @Size(max = 200, message = "selections must contain at most 200 items")
    @Schema(description = "Selected mappings (occurrence indexes refer to the propose response)")
    private List<ParameterizeSelection> selections;
}
