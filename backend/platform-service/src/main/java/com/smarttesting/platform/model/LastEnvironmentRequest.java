package com.smarttesting.platform.model;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import javax.validation.constraints.Size;

/**
 * PUT /api/platform/projects/{projectId}/last-environment 请求体：设置项目当前环境（空 = 清除）。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Set project current environment request")
public class LastEnvironmentRequest {

    @Size(max = 64, message = "environmentId length must be at most 64")
    @Schema(description = "Environment ID (null / empty → clear)", maxLength = 64)
    private String environmentId;
}
