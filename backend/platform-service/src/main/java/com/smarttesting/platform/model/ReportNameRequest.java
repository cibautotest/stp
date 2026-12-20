package com.smarttesting.platform.model;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import javax.validation.constraints.NotBlank;
import javax.validation.constraints.Size;

@Data
@Schema(description = "报告改名请求")
public class ReportNameRequest {

    @NotBlank(message = "name is required")
    @Size(max = 255, message = "name length must be at most 255")
    @Schema(description = "新的报告名称", requiredMode = Schema.RequiredMode.REQUIRED, maxLength = 255)
    private String name;
}
