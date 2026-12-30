package com.smarttesting.platform.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import javax.validation.constraints.NotBlank;
import javax.validation.constraints.Pattern;
import javax.validation.constraints.Size;
import java.time.LocalDateTime;

@Data
@Schema(description = "Test case")
@TableName("test_cases")
public class TestCase {

    @TableId(type = IdType.ASSIGN_ID)
    @Size(max = 64, message = "id length must be at most 64")
    @Schema(description = "Case ID", maxLength = 64)
    private String id;

    @Size(max = 64, message = "projectId length must be at most 64")
    @Schema(description = "Project ID", maxLength = 64)
    private String projectId;

    @NotBlank(message = "directoryId is required")
    @Size(max = 64, message = "directoryId length must be at most 64")
    @Schema(description = "Directory ID", requiredMode = Schema.RequiredMode.REQUIRED, maxLength = 64)
    private String directoryId;

    @Size(max = 64, message = "loginMethodId length must be at most 64")
    @Schema(description = "Reusable login method ID (empty means no login)", maxLength = 64)
    private String loginMethodId;

    @NotBlank(message = "name is required")
    @Size(max = 100, message = "name length must be at most 100")
    @Schema(description = "Case name", example = "Baidu search test", requiredMode = Schema.RequiredMode.REQUIRED, maxLength = 100)
    private String name;

    @Size(max = 1000, message = "description length must be at most 1000")
    @Schema(description = "Case description", maxLength = 1000)
    private String description;

    @Size(max = 64, message = "environmentId length must be at most 64")
    @Schema(description = "Execution environment ID (environments.id). Case-level: only this case uses it; empty = no environment", maxLength = 64)
    private String environmentId;

    @Size(max = 200000, message = "caseVariables length must be at most 200000")
    @Schema(description = "Case variables as a nested JSON object (same rules as environment variables); referenced as ${case.path}. Missing = unchanged, {} = cleared", maxLength = 200000)
    private String caseVariables;

    @Size(max = 200000, message = "caseVariableSources length must be at most 200000")
    @Schema(description = "Case variable source marks as a JSON object (variable path → manual / import); display only", maxLength = 200000)
    private String caseVariableSources;

    @NotBlank(message = "nlp is required")
    @Size(max = 20000, message = "nlp length must be at most 20000")
    @Schema(description = "Natural-language test instruction", requiredMode = Schema.RequiredMode.REQUIRED, maxLength = 20000)
    private String nlp;

    @Size(max = 200000, message = "stepContexts length must be at most 200000")
    @Schema(description = "Per-step supplementary context JSON object keyed by 0-based non-empty NLP line index", maxLength = 200000)
    private String stepContexts;

    @Size(max = 500000, message = "steps length must be at most 500000")
    @Schema(description = "Unified step list JSON array (single source of truth); each step has id/type/name/params/description/cacheable/output. nlp is derived from it.", maxLength = 500000)
    private String steps;

    /** 请求侧瞬态标记：true 表示 nlp 已由统一 NLP 优化服务产出，创建时跳过二次标准化（不落库） */
    @TableField(exist = false)
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @Schema(description = "Request-only flag: nlp already produced by NLP optimize service, skip standardization on create", hidden = true)
    private Boolean nlpOptimized;

    @Size(max = 200000, message = "yamlFlow length must be at most 200000")
    @Schema(description = "YAML flow definition", maxLength = 200000)
    private String yamlFlow;

    @Pattern(regexp = "NLP|YAML|CODE|nlp|yaml|code", message = "executionMode must be NLP, YAML or CODE")
    @Schema(description = "Execution mode", allowableValues = {"NLP", "YAML", "CODE"})
    private String executionMode;

    @Size(max = 20000, message = "executionConfig length must be at most 20000")
    @Schema(description = "Per-case execution configuration JSON (dispatchMode/loginMethodId/executionMode/headless/deepLocate/replanningCycleLimit/params); null = defaults", maxLength = 20000)
    private String executionConfig;

    @Size(max = 200000, message = "script length must be at most 200000")
    @Schema(description = "Recorded Playwright TypeScript script (async function run(stp)), only for CODE mode", maxLength = 200000)
    private String script;

    @Pattern(regexp = "NONE|RECORDED|STALE|none|recorded|stale", message = "scriptStatus is invalid")
    @Schema(description = "Recorded script status: NONE / RECORDED / STALE", allowableValues = {"NONE", "RECORDED", "STALE"})
    private String scriptStatus;

    @Size(max = 64, message = "scriptSourceExecutionId length must be at most 64")
    @Schema(description = "Source execution ID that produced the recorded script", maxLength = 64)
    private String scriptSourceExecutionId;

    @Schema(description = "Recorded time of the Playwright script")
    private LocalDateTime scriptRecordedAt;

    @Size(max = 1000, message = "url length must be at most 1000")
    @Schema(description = "Target page URL", maxLength = 1000)
    private String url;

    /**
     * 本用例引用到的变量路径（`\n` 分隔、去重、保持出现顺序）：由 nlp / yamlFlow / script / url 中的 `${路径}` 解析而来，
     * 每次保存时重算。变量引用只与叶子路径有关，与环境无关。
     */
    @Size(max = 20000, message = "variableRefs length must be at most 20000")
    @Schema(description = "Referenced variable paths (newline separated), recomputed on save", maxLength = 20000)
    private String variableRefs;

    @Pattern(regexp = "PENDING|RUNNING|SUCCESS|FAILED|PASSED|ERROR|CANCELLED|pending|running|success|failed|passed|error|cancelled", message = "status is invalid")
    @Schema(description = "Execution status", example = "PENDING", allowableValues = {"PENDING", "RUNNING", "SUCCESS", "FAILED", "PASSED", "ERROR", "CANCELLED"})
    private String status;

    @Size(max = 20000, message = "aiConfigSnapshot length must be at most 20000")
    @Schema(description = "AI configuration snapshot", maxLength = 20000)
    private String aiConfigSnapshot;

    @Schema(description = "Last executed time")
    private LocalDateTime executedAt;

    @Schema(description = "Report generated time")
    private LocalDateTime reportGeneratedAt;

    @Size(max = 1000, message = "htmlReportPath length must be at most 1000")
    @Schema(description = "HTML report path", maxLength = 1000)
    private String htmlReportPath;

    @Size(max = 1000, message = "fullReportPath length must be at most 1000")
    @Schema(description = "Full report path", maxLength = 1000)
    private String fullReportPath;

    @Schema(description = "最近一次手动/创建即执行/批量执行报告ID（测试计划内报告不写入）")
    private Long lastReportId;

    @TableField(exist = false)
    @Schema(description = "最近报告状态（查询时补充）")
    private String lastReportStatus;

    @Size(max = 500000, message = "cacheContent length must be at most 500000")
    @Schema(description = "Midscene UI cache content", maxLength = 500000)
    private String cacheContent;

    @TableField(fill = FieldFill.INSERT)
    @Schema(description = "Created time")
    private LocalDateTime createdAt;

    @Schema(description = "创建人用户ID")
    private Long createdBy;

    @TableField(exist = false)
    @Schema(description = "创建人展示名（查询时补充）")
    private String createdByName;

    @Schema(description = "更新人用户ID")
    private Long updatedBy;

    @TableField(exist = false)
    @Schema(description = "更新人展示名（查询时补充）")
    private String updatedByName;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    @Schema(description = "Updated time")
    private LocalDateTime updatedAt;

    @TableLogic
    @Schema(description = "Logic deleted flag", hidden = true)
    private Integer deleted;
}
