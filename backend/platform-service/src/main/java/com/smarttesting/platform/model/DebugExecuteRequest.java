package com.smarttesting.platform.model;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import javax.validation.constraints.NotBlank;
import javax.validation.constraints.Pattern;
import javax.validation.constraints.Size;
import java.util.Map;

@Data
@Schema(description = "Debug execute request")
public class DebugExecuteRequest {

    @NotBlank(message = "projectId is required")
    @Size(max = 64, message = "projectId length must be at most 64")
    @Schema(description = "Project ID", requiredMode = Schema.RequiredMode.REQUIRED, maxLength = 64)
    private String projectId;

    @Size(max = 100, message = "name length must be at most 100")
    @Schema(description = "Case name", maxLength = 100)
    private String name;

    @Size(max = 200000, message = "yamlScript length must be at most 200000")
    @Schema(description = "YAML script. Required when executionMode is YAML.", maxLength = 200000)
    private String yamlScript;

    @Size(max = 20000, message = "nlp length must be at most 20000")
    @Schema(description = "Natural-language instruction. Required unless executionMode is YAML.", maxLength = 20000)
    private String nlp;

    @Size(max = 200000, message = "stepContexts length must be at most 200000")
    @Schema(description = "Per-step supplementary context JSON object (NLP mode only)", maxLength = 200000)
    private String stepContexts;

    @Size(max = 500000, message = "steps length must be at most 500000")
    @Schema(description = "Unified structured steps JSON array (NLP mode opType-dispatched); nlp derived from it when present", maxLength = 500000)
    private String steps;

    @Schema(description = "Whether browser runs in headless mode")
    private Boolean headless;

    @Pattern(regexp = "NLP|YAML|nlp|yaml", message = "executionMode must be NLP or YAML")
    @Schema(description = "Execution mode", allowableValues = {"NLP", "YAML"})
    private String executionMode;

    @Size(max = 64, message = "environmentId length must be at most 64")
    @Schema(description = "Environment ID for this debug run (empty → project current environment)", maxLength = 64)
    private String environmentId;

    @Schema(description = "Parameter overrides (placeholder name as written → value). null / empty string = do not override.")
    private Map<String, String> params;

    @Size(max = 200000, message = "caseVariables length must be at most 200000")
    @Schema(description = "Case variables as a nested JSON object (page draft), referenced as ${case.path}", maxLength = 200000)
    private String caseVariables;
}
