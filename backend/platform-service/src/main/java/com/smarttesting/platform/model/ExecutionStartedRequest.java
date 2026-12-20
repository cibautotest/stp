package com.smarttesting.platform.model;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import javax.validation.constraints.NotBlank;
import javax.validation.constraints.Size;

@Data
@Schema(description = "执行开始回调请求")
public class ExecutionStartedRequest {

    @NotBlank(message = "caseId is required")
    @Size(max = 64, message = "caseId length must be at most 64")
    @Schema(description = "Case ID", requiredMode = Schema.RequiredMode.REQUIRED, maxLength = 64)
    private String caseId;

    @Size(max = 128, message = "executionId length must be at most 128")
    @Schema(description = "Execution ID", maxLength = 128)
    private String executionId;

    @Size(max = 64, message = "reportId length must be at most 64")
    @Schema(description = "Report ID", maxLength = 64)
    private String reportId;
}
