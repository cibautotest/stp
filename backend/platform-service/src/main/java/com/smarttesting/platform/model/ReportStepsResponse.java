package com.smarttesting.platform.model;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.util.List;

/** 报告执行记录步骤列表响应 */
@Data
public class ReportStepsResponse {

    @Schema(description = "报告ID")
    private Long reportId;

    @Schema(description = "所属测试报告名称")
    private String reportName;

    @Schema(description = "报告状态: pending/starting/running/success/error/cancel")
    private String status;

    @Schema(description = "报告是否已终态")
    private Boolean finished;

    @Schema(description = "步骤列表")
    private List<ReportStepView> steps;
}
