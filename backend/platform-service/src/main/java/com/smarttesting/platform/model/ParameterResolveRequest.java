package com.smarttesting.platform.model;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.NoArgsConstructor;

import javax.validation.constraints.NotBlank;
import javax.validation.constraints.Size;
import java.util.List;

/**
 * POST /api/platform/params/resolve 请求：分析若干文本中占位符的取值与来源（供编辑器悬停/点击与执行弹窗使用）。
 */
@Data
@NoArgsConstructor
@Schema(description = "Placeholder resolution request")
public class ParameterResolveRequest {

    @NotBlank(message = "projectId is required")
    @Size(max = 64, message = "projectId length must be at most 64")
    @Schema(description = "Project ID", requiredMode = Schema.RequiredMode.REQUIRED)
    private String projectId;

    @Size(max = 64, message = "environmentId length must be at most 64")
    @Schema(description = "Environment ID (empty → project current environment)", maxLength = 64)
    private String environmentId;

    @Size(max = 200000, message = "caseVariables length must be at most 200000")
    @Schema(description = "Case variables as a nested JSON object (page draft), referenced as ${case.path}", maxLength = 200000)
    private String caseVariables;

    @Size(max = 16, message = "texts must contain at most 16 items")
    @Schema(description = "Texts to scan (nlp / yaml / script / url / login fields)")
    private List<@Size(max = 200000) String> texts;

    public ParameterResolveRequest(String projectId, String environmentId, List<String> texts) {
        this(projectId, environmentId, null, texts);
    }

    public ParameterResolveRequest(String projectId, String environmentId, String caseVariables, List<String> texts) {
        this.projectId = projectId;
        this.environmentId = environmentId;
        this.caseVariables = caseVariables;
        this.texts = texts;
    }
}
