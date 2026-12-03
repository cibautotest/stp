package com.smarttesting.platform.model;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import javax.validation.constraints.Size;

/**
 * POST /plans/{id}/execute 可选请求体：计划执行所用环境（空 → 各用例项目的当前环境）。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Plan execute request")
public class PlanExecuteRequest {

    @Size(max = 64, message = "environmentId length must be at most 64")
    @Schema(description = "Environment ID applied to every case in the plan (empty → project current environment)", maxLength = 64)
    private String environmentId;
}
