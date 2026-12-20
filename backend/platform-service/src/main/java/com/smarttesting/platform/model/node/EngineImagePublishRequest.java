package com.smarttesting.platform.model.node;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import javax.validation.constraints.NotBlank;
import javax.validation.constraints.Pattern;
import javax.validation.constraints.Size;

/** 发布执行引擎镜像 */
@Data
@Schema(description = "Publish an engine image version")
public class EngineImagePublishRequest {

    @NotBlank(message = "image is required")
    @Size(max = 255, message = "image length must be at most 255")
    @Schema(description = "Full image name", requiredMode = Schema.RequiredMode.REQUIRED, example = "registry.example.com/stp/execute-service:1.0.0")
    private String image;

    @Size(max = 64, message = "version length must be at most 64")
    @Pattern(regexp = "|[A-Za-z0-9_.-]{1,64}", message = "version may only contain letters, digits, '_', '.', '-'")
    @Schema(description = "Version label (defaults to the image tag)", maxLength = 64)
    private String version;

    @Size(max = 255, message = "remark length must be at most 255")
    @Schema(description = "Remark", maxLength = 255)
    private String remark;
}
