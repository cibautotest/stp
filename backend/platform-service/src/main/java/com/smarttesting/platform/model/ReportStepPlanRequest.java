package com.smarttesting.platform.model;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import javax.validation.Valid;
import javax.validation.constraints.Min;
import javax.validation.constraints.NotEmpty;
import javax.validation.constraints.NotNull;
import javax.validation.constraints.Size;
import java.util.List;

/** 执行引擎上报步骤计划请求 */
@Data
public class ReportStepPlanRequest {

    @Size(max = 128, message = "executionId length must be at most 128")
    private String executionId;

    @NotNull(message = "steps is required")
    @NotEmpty(message = "steps must not be empty")
    @Valid
    private List<StepItem> steps;

    @Data
    public static class StepItem {
        @NotNull(message = "index is required")
        @Min(value = 0, message = "index must be >= 0")
        private Integer index;

        @NotNull(message = "label is required")
        @Size(max = 2000, message = "label length must be at most 2000")
        private String label;

        @Schema(description = "login/business")
        private String phase;
    }
}
