package com.smarttesting.platform.model;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import javax.validation.constraints.Min;
import javax.validation.constraints.NotBlank;
import javax.validation.constraints.Pattern;
import javax.validation.constraints.Size;

/** 执行引擎上报单步结束请求（状态 + 耗时 + 错误 + JPEG base64 截图） */
@Data
public class ReportStepFinishRequest {

    @Size(max = 128, message = "executionId length must be at most 128")
    private String executionId;

    @NotBlank(message = "status is required")
    @Pattern(regexp = "success|error", message = "status must be success or error")
    @Schema(description = "success/error")
    private String status;

    @Min(value = 0, message = "durationMs must be >= 0")
    private Long durationMs;

    @Size(max = 2000, message = "errorMessage length must be at most 2000")
    private String errorMessage;

    @Schema(description = "步骤截图 JPEG base64")
    private String screenshot;
}
