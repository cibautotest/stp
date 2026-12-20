package com.smarttesting.platform.model.node;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import javax.validation.constraints.Max;
import javax.validation.constraints.Min;
import javax.validation.constraints.NotBlank;
import javax.validation.constraints.Size;

@Data
@Schema(description = "Create execution node request")
public class NodeCreateRequest {

    @NotBlank(message = "name is required")
    @Size(max = 128, message = "name length must be at most 128")
    @Schema(description = "Node name", requiredMode = Schema.RequiredMode.REQUIRED, maxLength = 128)
    private String name;

    @Min(value = 1, message = "maxConcurrent must be between 1 and 32")
    @Max(value = 32, message = "maxConcurrent must be between 1 and 32")
    @Schema(description = "Max concurrent job containers (default 2)", allowableValues = {"1", "32"})
    private Integer maxConcurrent;

    @Schema(description = "Node labels (reserved)")
    private java.util.Map<String, String> labels;
}
