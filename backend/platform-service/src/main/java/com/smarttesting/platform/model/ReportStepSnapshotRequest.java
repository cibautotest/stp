package com.smarttesting.platform.model;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import javax.validation.Valid;
import javax.validation.constraints.Min;
import javax.validation.constraints.NotBlank;
import javax.validation.constraints.NotNull;
import javax.validation.constraints.Pattern;
import javax.validation.constraints.Size;
import java.util.List;

/** 执行引擎终态兜底对账请求（仅状态与耗时，不含截图） */
@Data
public class ReportStepSnapshotRequest {

    @Size(max = 128, message = "executionId length must be at most 128")
    private String executionId;

    @NotNull(message = "steps is required")
    @Valid
    private List<StepItem> steps;

    @Data
    public static class StepItem {
        @NotNull(message = "index is required")
        @Min(value = 0, message = "index must be >= 0")
        private Integer index;

        @NotBlank(message = "status is required")
        @Pattern(regexp = "success|error", message = "status must be success or error")
        private String status;

        @Min(value = 0, message = "durationMs must be >= 0")
        private Long durationMs;

        @Size(max = 2000, message = "errorMessage length must be at most 2000")
        private String errorMessage;
    }
}
