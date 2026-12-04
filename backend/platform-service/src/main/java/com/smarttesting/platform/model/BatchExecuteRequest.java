package com.smarttesting.platform.model;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import javax.validation.constraints.NotEmpty;
import javax.validation.constraints.Size;
import java.util.List;

@Data
@Schema(description = "Batch execute request")
public class BatchExecuteRequest {

    @NotEmpty(message = "caseIds is required")
    @Size(max = 200, message = "caseIds size must be at most 200")
    @Schema(description = "Case ID list", requiredMode = Schema.RequiredMode.REQUIRED)
    private List<@Size(max = 64, message = "caseId length must be at most 64") String> caseIds;

    @Size(max = 64, message = "environmentId length must be at most 64")
    @Schema(description = "Environment ID applied to every case in the batch (empty → each case's project current environment)", maxLength = 64)
    private String environmentId;
}
