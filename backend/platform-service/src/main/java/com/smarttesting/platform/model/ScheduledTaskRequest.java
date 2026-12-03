package com.smarttesting.platform.model;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import javax.validation.constraints.NotBlank;
import javax.validation.constraints.Pattern;
import javax.validation.constraints.Size;
import java.util.List;

@Data
@Schema(description = "创建/更新定时任务请求")
public class ScheduledTaskRequest {

    @NotBlank(message = "projectId is required")
    @Size(max = 64, message = "projectId length must be at most 64")
    @Schema(description = "所属项目ID", requiredMode = Schema.RequiredMode.REQUIRED, maxLength = 64)
    private String projectId;

    @NotBlank(message = "name is required")
    @Size(max = 128, message = "name length must be at most 128")
    @Schema(description = "任务名称", requiredMode = Schema.RequiredMode.REQUIRED, maxLength = 128)
    private String name;

    @Size(max = 500, message = "description length must be at most 500")
    @Schema(description = "任务描述", maxLength = 500)
    private String description;

    @NotBlank(message = "targetType is required")
    @Pattern(regexp = "PLAN|CASE|plan|case", message = "targetType must be PLAN or CASE")
    @Schema(description = "执行对象: PLAN(测试计划)/CASE(用例集)", requiredMode = Schema.RequiredMode.REQUIRED)
    private String targetType;

    @Size(max = 64, message = "planId length must be at most 64")
    @Schema(description = "targetType=PLAN 时的计划ID", maxLength = 64)
    private String planId;

    @Size(max = 200, message = "caseIds size must be at most 200")
    @Schema(description = "targetType=CASE 时的用例ID快照（顺序即执行顺序）")
    private List<@Size(max = 64, message = "caseId length must be at most 64") String> caseIds;

    @NotBlank(message = "cronExpression is required")
    @Size(max = 64, message = "cronExpression length must be at most 64")
    @Schema(description = "cron 表达式（5 段：分 时 日 月 周；周 1=周日 … 7=周六）",
            requiredMode = Schema.RequiredMode.REQUIRED, maxLength = 64, example = "0 2 * * *")
    private String cronExpression;

    @Size(max = 64, message = "environmentId length must be at most 64")
    @Schema(description = "执行环境ID（空 = 跟随各用例/项目当前环境）", maxLength = 64)
    private String environmentId;

    @Schema(description = "是否启用（默认 true）")
    private Boolean enabled;
}
