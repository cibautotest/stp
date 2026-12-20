package com.smarttesting.platform.model;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import javax.validation.constraints.Max;
import javax.validation.constraints.Min;
import javax.validation.constraints.Pattern;
import javax.validation.constraints.Size;
import java.util.Map;

@Data
@Schema(description = "Execute existing case request")
public class ExecuteCaseRequest {

    @Size(max = 200000, message = "customYaml length must be at most 200000")
    @Schema(description = "Custom YAML content", maxLength = 200000)
    private String customYaml;

    @Schema(description = "Whether to run browser in headless mode", example = "true")
    private Boolean headless;

    @Schema(description = "Midscene deep locate for each step (more accurate element location, slower)", example = "false")
    private Boolean deepLocate;

    @Min(value = 1, message = "replanningCycleLimit must be at least 1")
    @Max(value = 50, message = "replanningCycleLimit must be at most 50")
    @Schema(description = "Midscene replanning cycle limit per step; absent = Midscene default", minimum = "1", maximum = "50", example = "3")
    private Integer replanningCycleLimit;

    @Pattern(regexp = "NLP|YAML|CODE|nlp|yaml|code", message = "executionMode must be NLP, YAML or CODE")
    @Schema(description = "Execution mode", allowableValues = {"NLP", "YAML", "CODE"}, example = "YAML")
    private String executionMode;

    @Pattern(regexp = "PLATFORM|LOCAL|platform|local", message = "dispatchMode must be PLATFORM or LOCAL")
    @Schema(description = "Execution route override: PLATFORM (managed node) / LOCAL (local execute service); absent = use case execution config or default rule", allowableValues = {"PLATFORM", "LOCAL"})
    private String dispatchMode;

    @Size(max = 64, message = "environmentId length must be at most 64")
    @Schema(description = "Environment ID for this execution (empty → project current environment)", maxLength = 64)
    private String environmentId;

    @Schema(description = "Parameter overrides (name → value). null / empty string = do not override; unresolved placeholders are kept as-is.")
    private Map<String, String> params;

    @Size(max = 64, message = "loginMethodId length must be at most 64")
    @Schema(description = "Login account used for this execution only. Absent / null = keep the case binding (or the environment default); "
            + "empty string = run without login; otherwise the login method id, which must belong to the same project", maxLength = 64)
    private String loginMethodId;
}
