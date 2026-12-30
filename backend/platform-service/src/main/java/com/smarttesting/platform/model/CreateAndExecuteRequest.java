package com.smarttesting.platform.model;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import javax.validation.constraints.Max;
import javax.validation.constraints.Min;
import javax.validation.constraints.NotBlank;
import javax.validation.constraints.Pattern;
import javax.validation.constraints.Size;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Create case and execute request")
public class CreateAndExecuteRequest {

    @NotBlank(message = "projectId is required")
    @Size(max = 64, message = "projectId length must be at most 64")
    @Schema(description = "Project ID", requiredMode = Schema.RequiredMode.REQUIRED, maxLength = 64)
    private String projectId;

    @NotBlank(message = "directoryId is required")
    @Size(max = 64, message = "directoryId length must be at most 64")
    @Schema(description = "Case directory ID under the project", requiredMode = Schema.RequiredMode.REQUIRED, maxLength = 64)
    private String directoryId;

    @Size(max = 64, message = "loginMethodId length must be at most 64")
    @Schema(description = "Reusable login method ID (empty means no login)", maxLength = 64)
    private String loginMethodId;

    @Size(max = 1000, message = "targetUrl length must be at most 1000")
    @Schema(description = "Target page URL (plugin sync: navigate without mixing into NLP text)", maxLength = 1000)
    private String targetUrl;

    @NotBlank(message = "name is required")
    @Size(max = 100, message = "name length must be at most 100")
    @Schema(description = "Case name", requiredMode = Schema.RequiredMode.REQUIRED, maxLength = 100)
    private String name;

    @Size(max = 1000, message = "description length must be at most 1000")
    @Schema(description = "Case description", maxLength = 1000)
    private String description;

    @Size(max = 20000, message = "nlp length must be at most 20000")
    @Schema(description = "Natural-language test instruction. Required unless executionMode is YAML.", maxLength = 20000)
    private String nlp;

    @Size(max = 500000, message = "steps length must be at most 500000")
    @Schema(description = "Unified structured steps JSON array (single source of truth); nlp derived from it when present", maxLength = 500000)
    private String steps;

    @Size(max = 200000, message = "customYaml length must be at most 200000")
    @Schema(description = "Custom YAML script", maxLength = 200000)
    private String customYaml;

    @Schema(description = "Whether browser runs in headless mode")
    private Boolean headless;

    @Schema(description = "Midscene deep locate for each step (more accurate element location, slower)", example = "false")
    private Boolean deepLocate;

    @Min(value = 1, message = "replanningCycleLimit must be at least 1")
    @Max(value = 50, message = "replanningCycleLimit must be at most 50")
    @Schema(description = "Midscene replanning cycle limit per step; absent = Midscene default", minimum = "1", maximum = "50", example = "3")
    private Integer replanningCycleLimit;

    @Pattern(regexp = "NLP|YAML|nlp|yaml", message = "executionMode must be NLP or YAML")
    @Schema(description = "Execution mode", allowableValues = {"NLP", "YAML"})
    private String executionMode;

    @Size(max = 64, message = "environmentId length must be at most 64")
    @Schema(description = "Environment ID for this execution (empty → project current environment)", maxLength = 64)
    private String environmentId;

    @Schema(description = "Page data collected by the plugin while recording: { namespace: { field: value } }. "
            + "Written into the environment variables of environmentId (existing values win); steps reference them as ${namespace.field}",
            example = "{\"customer_page\": {\"name\": \"张三\"}}")
    private java.util.Map<String, java.util.Map<String, String>> midsceneJson;
}
