package com.smarttesting.platform.controller;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.smarttesting.platform.entity.TestCase;
import com.smarttesting.platform.entity.TestPlan;
import com.smarttesting.platform.model.CaseIdsRequest;
import com.smarttesting.platform.model.PageResult;
import com.smarttesting.platform.model.PlanExecuteRequest;
import com.smarttesting.platform.model.PlanOverviewResponse;
import com.smarttesting.platform.model.PlanUpdateRequest;
import com.smarttesting.platform.model.TestPlanCreateRequest;
import com.smarttesting.platform.service.ExecutionDispatcher;
import com.smarttesting.platform.service.PlanExecutionService;
import com.smarttesting.platform.service.TestPlanService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import javax.annotation.Resource;
import javax.validation.Valid;
import javax.validation.constraints.Max;
import javax.validation.constraints.Min;
import javax.validation.constraints.Size;
import java.util.List;
import java.util.Map;

@Tag(name = "Test Plans", description = "Test plan CRUD, case assignment and execution APIs")
@RestController
@RequestMapping("/api/platform/plans")
@Validated
public class TestPlanController {

    @Resource
    private TestPlanService testPlanService;

    @Resource
    private PlanExecutionService planExecutionService;

    @Resource
    private ExecutionDispatcher executionDispatcher;

    @Operation(summary = "List test plans")
    @GetMapping
    public ResponseEntity<List<TestPlan>> list(
            @Parameter(description = "Project ID filter", schema = @Schema(maxLength = 64)) @Size(max = 64) @RequestParam(required = false) String projectId,
            Authentication authentication) {
        Long userId = authentication != null ? (Long) authentication.getPrincipal() : null;
        String role = authentication != null ?
                authentication.getAuthorities().stream().findFirst()
                        .map(a -> a.getAuthority().replace("ROLE_", "").toLowerCase())
                        .orElse("general") : "general";

        if (projectId != null && !projectId.isBlank()) {
            return ResponseEntity.ok(testPlanService.listByProject(projectId, userId, role));
        }
        return ResponseEntity.ok(testPlanService.listWithAuth(userId, role));
    }

    @Operation(summary = "Get test plan detail")
    @GetMapping("/{id}")
    public ResponseEntity<TestPlan> getById(@Parameter(description = "Plan ID") @Size(max = 64) @PathVariable String id) {
        TestPlan plan = testPlanService.getById(id);
        if (plan == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).build();
        }
        return ResponseEntity.ok(plan);
    }

    @Operation(summary = "Partial update plan info", description = "只更新 name / description 中传入的字段")
    @PatchMapping("/{id}")
    public ResponseEntity<?> updateInfo(@Parameter(description = "Plan ID") @Size(max = 64) @PathVariable String id,
                                        @Valid @RequestBody PlanUpdateRequest body) {
        TestPlan existing = testPlanService.getById(id);
        if (existing == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "Plan not found"));
        }
        try {
            TestPlan updated = testPlanService.updateInfo(id, body.getName(), body.getDescription());
            return ResponseEntity.ok(updated);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @Operation(summary = "Get test plan overview", description = "计划信息、创建人、关联用例数与最近一次计划报告")
    @GetMapping("/{id}/overview")
    public ResponseEntity<?> overview(@Parameter(description = "Plan ID") @Size(max = 64) @PathVariable String id) {
        PlanOverviewResponse overview = testPlanService.getOverview(id);
        if (overview == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "Plan not found"));
        }
        return ResponseEntity.ok(overview);
    }

    @Operation(summary = "Page associated cases of plan", description = "按关联顺序分页，支持目录（含子目录）与名称搜索")
    @GetMapping("/{id}/cases/paged")
    public ResponseEntity<?> pagePlanCases(
            @Parameter(description = "Plan ID") @Size(max = 64) @PathVariable String id,
            @Parameter(description = "Page number") @Min(1) @RequestParam(defaultValue = "1") int page,
            @Parameter(description = "Page size") @Min(1) @Max(100) @RequestParam(defaultValue = "10") int size,
            @Parameter(description = "Directory ID (含子目录)") @Size(max = 64) @RequestParam(required = false) String directoryId,
            @Parameter(description = "Case name keyword") @Size(max = 100) @RequestParam(required = false) String keyword) {
        TestPlan plan = testPlanService.getById(id);
        if (plan == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "Plan not found"));
        }
        IPage<TestCase> result = testPlanService.pagePlanCases(plan, page, size, directoryId, keyword);
        return ResponseEntity.ok(PageResult.of(result.getTotal(), result.getCurrent(), result.getSize(), result.getRecords()));
    }

    @Operation(summary = "Page unassociated cases of plan", description = "项目下尚未关联到该计划的用例分页，支持目录（含子目录）与名称搜索")
    @GetMapping("/{id}/cases/unassociated")
    public ResponseEntity<?> pageUnassociatedCases(
            @Parameter(description = "Plan ID") @Size(max = 64) @PathVariable String id,
            @Parameter(description = "Page number") @Min(1) @RequestParam(defaultValue = "1") int page,
            @Parameter(description = "Page size") @Min(1) @Max(100) @RequestParam(defaultValue = "10") int size,
            @Parameter(description = "Directory ID (含子目录)") @Size(max = 64) @RequestParam(required = false) String directoryId,
            @Parameter(description = "Case name keyword") @Size(max = 100) @RequestParam(required = false) String keyword) {
        TestPlan plan = testPlanService.getById(id);
        if (plan == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "Plan not found"));
        }
        IPage<TestCase> result = testPlanService.pageUnassociatedCases(plan, page, size, directoryId, keyword);
        return ResponseEntity.ok(PageResult.of(result.getTotal(), result.getCurrent(), result.getSize(), result.getRecords()));
    }

    @Operation(summary = "Create test plan", description = "Create a plan and optionally attach cases.")
    @PostMapping
    public ResponseEntity<?> create(@Parameter(description = "Plan payload") @Valid @RequestBody TestPlanCreateRequest body,
                                    Authentication authentication) {
        TestPlan plan = new TestPlan();
        plan.setName(body.getName());
        plan.setProjectId(body.getProjectId());
        plan.setDescription(body.getDescription() != null ? body.getDescription() : "");

        Long userId = authentication != null ? (Long) authentication.getPrincipal() : null;
        TestPlan created = testPlanService.createPlan(plan, body.getCaseIds(), userId);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @Operation(summary = "Update test plan")
    @PutMapping("/{id}")
    public ResponseEntity<?> update(@Parameter(description = "Plan ID") @Size(max = 64) @PathVariable String id,
                                    @Parameter(description = "Plan payload") @Valid @RequestBody TestPlan plan) {
        TestPlan existing = testPlanService.getById(id);
        if (existing == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "Plan not found"));
        }
        plan.setId(id);
        testPlanService.updateById(plan);
        if (plan.getExecutionConfig() != null && plan.getExecutionConfig().isBlank()) {
            testPlanService.update(null, new com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper<TestPlan>()
                    .eq("id", id).set("execution_config", null));
        }
        return ResponseEntity.ok(testPlanService.getById(id));
    }

    @Operation(summary = "Update test plan execution config")
    @PutMapping("/{id}/execution-config")
    public ResponseEntity<?> updateExecutionConfig(
            @Parameter(description = "Plan ID") @Size(max = 64) @PathVariable String id,
            @Valid @RequestBody(required = false) com.smarttesting.platform.model.PlanExecutionConfigRequest body) {
        TestPlan existing = testPlanService.getById(id);
        if (existing == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "Plan not found"));
        }
        String raw = body == null ? null : body.getExecutionConfig();
        String normalized = raw == null || raw.isBlank() ? null : raw.trim();
        if (normalized != null && com.smarttesting.platform.model.CaseExecutionConfig.parse(normalized) == null) {
            return ResponseEntity.badRequest().body(Map.of("error", "执行配置格式不正确"));
        }
        testPlanService.update(null, new com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper<TestPlan>()
                .eq("id", id).set("execution_config", normalized));
        return ResponseEntity.ok(testPlanService.getById(id));
    }

    @Operation(summary = "Delete test plan")
    @DeleteMapping("/{id}")
    public ResponseEntity<?> delete(@Parameter(description = "Plan ID") @Size(max = 64) @PathVariable String id) {
        if (testPlanService.getById(id) == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "Plan not found"));
        }
        testPlanService.removeById(id);
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "List cases in test plan")
    @GetMapping("/{id}/cases")
    public ResponseEntity<List<TestCase>> getPlanCases(@Parameter(description = "Plan ID") @Size(max = 64) @PathVariable String id) {
        if (testPlanService.getById(id) == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).build();
        }
        return ResponseEntity.ok(testPlanService.getPlanCases(id));
    }

    @Operation(summary = "Add cases to test plan")
    @PostMapping("/{id}/cases")
    public ResponseEntity<?> addCasesToPlan(@Parameter(description = "Plan ID") @Size(max = 64) @PathVariable String id,
                                            @Parameter(description = "Case ID list") @Valid @RequestBody CaseIdsRequest body) {
        if (testPlanService.getById(id) == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "Plan not found"));
        }
        int added = testPlanService.addCasesToPlan(id, body.getCaseIds());
        return ResponseEntity.ok(Map.of("added", added));
    }

    @Operation(summary = "Remove case from test plan")
    @DeleteMapping("/{id}/cases/{caseId}")
    public ResponseEntity<?> removeCaseFromPlan(@Parameter(description = "Plan ID") @Size(max = 64) @PathVariable String id,
                                                @Parameter(description = "Case ID") @Size(max = 64) @PathVariable String caseId) {
        if (testPlanService.getById(id) == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "Plan not found"));
        }
        boolean removed = testPlanService.removeCaseFromPlan(id, caseId);
        if (!removed) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "Case is not in the plan"));
        }
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "Execute test plan", description = "Execute all cases in the plan in order and return batchId.")
    @PostMapping("/{id}/execute")
    public ResponseEntity<?> executePlan(@Parameter(description = "Plan ID") @Size(max = 64) @PathVariable String id,
                                         @Parameter(description = "Optional: environment for this run") @Valid @RequestBody(required = false) PlanExecuteRequest body,
                                         Authentication authentication) {
        TestPlan plan = testPlanService.getById(id);
        if (plan == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "Plan not found"));
        }

        int caseCount = testPlanService.getPlanCaseCount(id);
        if (caseCount == 0) {
            return ResponseEntity.badRequest().body(Map.of("error", "Plan has no cases"));
        }

        String batchId = PlanExecutionService.generateBatchId();
        Long userId = authentication != null ? (Long) authentication.getPrincipal() : null;
        com.smarttesting.platform.model.CaseExecutionConfig planConfig =
                com.smarttesting.platform.model.CaseExecutionConfig.parse(plan.getExecutionConfig());
        String planDispatchMode = planConfig != null
                ? com.smarttesting.platform.model.CaseExecutionConfig.effective(plan.getExecutionConfig(), false).getDispatchMode()
                : null;
        try {
            if (planDispatchMode != null) {
                executionDispatcher.assertExecutable(userId, plan.getProjectId(), planDispatchMode);
            } else {
                executionDispatcher.assertExecutable(userId, plan.getProjectId());
            }
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
        String environmentId = body != null ? body.getEnvironmentId() : null;
        com.smarttesting.platform.entity.PlanReport planReport;
        try {
            planReport = planExecutionService.preparePlanExecution(plan, batchId, userId, environmentId,
                    com.smarttesting.platform.util.ReportConstants.TRIGGER_MANUAL,
                    testPlanService.getPlanCases(id).stream().map(TestCase::getId).collect(java.util.stream.Collectors.toList()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
        planExecutionService.submitPreparedPlanCasesAsync(planReport, id, batchId, userId, environmentId,
                com.smarttesting.platform.util.ReportConstants.TRIGGER_MANUAL);

        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .body(Map.of("batchId", batchId, "planReportId", planReport.getId(), "totalCases", caseCount,
                        "message", "Plan execution submitted"));
    }
}
