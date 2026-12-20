package com.smarttesting.platform.model;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/** 报告步骤展示项 */
@Data
public class ReportStepView {

    @Schema(description = "步骤序号")
    private Integer index;

    @Schema(description = "步骤文案")
    private String label;

    @Schema(description = "阶段: login/business")
    private String phase;

    @Schema(description = "状态: pending/running/success/error")
    private String status;

    @Schema(description = "耗时（毫秒）")
    private Long durationMs;

    @Schema(description = "失败原因")
    private String errorMessage;

    @Schema(description = "步骤截图地址（无截图时为 null）")
    private String screenshotUrl;

    @Schema(description = "截图更新时间戳（毫秒，用于 URL 版本参数）")
    private Long screenshotUpdatedAt;
}
