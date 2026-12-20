package com.smarttesting.platform.model;

import com.smarttesting.platform.entity.PlanReport;
import com.smarttesting.platform.entity.TestPlan;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Data
@Schema(description = "测试计划概览")
public class PlanOverviewResponse {

    @Schema(description = "计划信息")
    private TestPlan plan;

    @Schema(description = "创建人展示名")
    private String createdByName;

    @Schema(description = "关联用例数")
    private int caseCount;

    @Schema(description = "最近一次计划报告（经 test_plans.last_report_id 关联，无则为空）")
    private PlanReport lastReport;
}
