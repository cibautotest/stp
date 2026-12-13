package com.smarttesting.platform.model;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.NoArgsConstructor;

import javax.validation.constraints.NotBlank;
import javax.validation.constraints.Pattern;
import javax.validation.constraints.Size;
import java.util.List;

/**
 * POST /api/platform/parameterize/propose 请求：对业务 NLP 计算参数化候选。
 */
@Data
@NoArgsConstructor
@Schema(description = "NLP parameterization proposal request")
public class ParameterizeProposeRequest {

    @NotBlank(message = "projectId is required")
    @Size(max = 64, message = "projectId length must be at most 64")
    @Schema(description = "Project ID", requiredMode = Schema.RequiredMode.REQUIRED, maxLength = 64)
    private String projectId;

    @Size(max = 64, message = "environmentId length must be at most 64")
    @Schema(description = "Environment whose variables are used as parameter sources; empty = case variables only", maxLength = 64)
    private String environmentId;

    @Schema(description = "用例变量 JSON 对象（页面草稿）")
    @Size(max = 200000, message = "caseVariables length must be at most 200000")
    private String caseVariables;

    @NotBlank(message = "nlp is required")
    @Size(max = 20000, message = "nlp length must be at most 20000")
    @Schema(description = "Business NLP text (without login steps)", requiredMode = Schema.RequiredMode.REQUIRED, maxLength = 20000)
    private String nlp;

    public ParameterizeProposeRequest(String projectId, String environmentId, String nlp) {
        this(projectId, environmentId, null, nlp);
    }

    public ParameterizeProposeRequest(String projectId, String environmentId, String caseVariables, String nlp) {
        this.projectId = projectId;
        this.environmentId = environmentId;
        this.caseVariables = caseVariables;
        this.nlp = nlp;
    }
}
