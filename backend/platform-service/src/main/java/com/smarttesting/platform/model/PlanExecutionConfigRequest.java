package com.smarttesting.platform.model;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import javax.validation.constraints.Size;

@Data
@Schema(description = "测试计划执行配置更新请求")
public class PlanExecutionConfigRequest {

    @Size(max = 20000, message = "executionConfig length must be at most 20000")
    @Schema(description = "计划执行配置 JSON；空串/null 表示清除配置", maxLength = 20000)
    private String executionConfig;
}
