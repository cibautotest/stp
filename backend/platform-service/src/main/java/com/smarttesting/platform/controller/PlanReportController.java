package com.smarttesting.platform.controller;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.smarttesting.platform.entity.PlanReport;
import com.smarttesting.platform.entity.Report;
import com.smarttesting.platform.model.PageResult;
import com.smarttesting.platform.model.ReportNameRequest;
import com.smarttesting.platform.service.PlanReportService;
import com.smarttesting.platform.service.ReportService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import javax.annotation.Resource;
import javax.validation.Valid;
import javax.validation.constraints.Max;
import javax.validation.constraints.Min;
import javax.validation.constraints.Positive;
import javax.validation.constraints.Size;
import java.util.Map;

@Tag(name = "Plan Reports", description = "Test plan execution reports")
@RestController
@RequestMapping("/api/platform/plan-reports")
@Validated
public class PlanReportController {

    @Resource
    private PlanReportService planReportService;

    @Resource
    private ReportService reportService;

    @Operation(summary = "List plan reports")
    @PreAuthorize("isAuthenticated()")
    @GetMapping
    public ResponseEntity<PageResult<PlanReport>> list(
            @Parameter(description = "Page number", schema = @Schema(minimum = "1")) @Min(1) @RequestParam(defaultValue = "1") int page,
            @Parameter(description = "Page size", schema = @Schema(minimum = "1", maximum = "100")) @Min(1) @Max(100) @RequestParam(defaultValue = "10") int size,
            @Parameter(description = "Project ID", schema = @Schema(maxLength = 64)) @Size(max = 64) @RequestParam(required = false) String projectId,
            @Parameter(description = "Environment ID", schema = @Schema(maxLength = 64)) @Size(max = 64) @RequestParam(required = false) String environmentId,
            @Parameter(description = "Executor user ID") @RequestParam(required = false) Long executorId,
            @Parameter(description = "Trigger type: manual/scheduled", schema = @Schema(maxLength = 16)) @Size(max = 16) @RequestParam(required = false) String triggerType,
            @Parameter(description = "Status: running/completed/cancel", schema = @Schema(maxLength = 16)) @Size(max = 16) @RequestParam(required = false) String status,
            Authentication authentication) {
        Long userId = getUserId(authentication);
        String role = getRole(authentication);
        IPage<PlanReport> result = planReportService.pagePlanReports(page, size, userId, role, projectId,
                environmentId, executorId, triggerType, status);
        return ResponseEntity.ok(PageResult.of(result.getTotal(), result.getCurrent(), result.getSize(), result.getRecords()));
    }

    @Operation(summary = "Get plan report detail")
    @PreAuthorize("isAuthenticated()")
    @GetMapping("/{id}")
    public ResponseEntity<?> detail(@Positive @PathVariable Long id, Authentication authentication) {
        PlanReport report = planReportService.findById(id);
        if (report == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "Plan report not found"));
        }
        if (!planReportService.canAccess(report, getUserId(authentication), getRole(authentication))) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("error", "Forbidden"));
        }
        return ResponseEntity.ok(planReportService.getDetail(id));
    }

    @Operation(summary = "List case reports of a plan report")
    @PreAuthorize("isAuthenticated()")
    @GetMapping("/{id}/cases")
    public ResponseEntity<?> cases(
            @Positive @PathVariable Long id,
            @Min(1) @RequestParam(defaultValue = "1") int page,
            @Min(1) @Max(100) @RequestParam(defaultValue = "10") int size,
            Authentication authentication) {
        PlanReport report = planReportService.findById(id);
        if (report == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "Plan report not found"));
        }
        if (!planReportService.canAccess(report, getUserId(authentication), getRole(authentication))) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("error", "Forbidden"));
        }
        IPage<Report> cases = reportService.pagePlanCaseReports(id, page, size);
        return ResponseEntity.ok(PageResult.of(cases.getTotal(), cases.getCurrent(), cases.getSize(), cases.getRecords()));
    }

    @Operation(summary = "Rename plan report")
    @PreAuthorize("isAuthenticated()")
    @PatchMapping("/{id}/name")
    public ResponseEntity<?> rename(@Positive @PathVariable Long id, @Valid @RequestBody ReportNameRequest body,
                                    Authentication authentication) {
        PlanReport report = planReportService.findById(id);
        if (report == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "Plan report not found"));
        }
        if (!planReportService.canAccess(report, getUserId(authentication), getRole(authentication))) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("error", "Forbidden"));
        }
        String name = body.getName() == null ? "" : body.getName().trim();
        if (name.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("error", "报告名称不能为空"));
        }
        return ResponseEntity.ok(planReportService.rename(id, name));
    }

    @Operation(summary = "Cancel running plan report")
    @PreAuthorize("isAuthenticated()")
    @PostMapping("/{id}/cancel")
    public ResponseEntity<?> cancel(@Positive @PathVariable Long id, Authentication authentication) {
        PlanReport report = planReportService.findById(id);
        if (report == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "Plan report not found"));
        }
        if (!planReportService.canAccess(report, getUserId(authentication), getRole(authentication))) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("error", "Forbidden"));
        }
        try {
            return ResponseEntity.ok(planReportService.cancel(id));
        } catch (IllegalStateException | IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @Operation(summary = "Delete plan report and cascade case reports")
    @PreAuthorize("isAuthenticated()")
    @DeleteMapping("/{id}")
    public ResponseEntity<?> delete(@Positive @PathVariable Long id, Authentication authentication) {
        PlanReport report = planReportService.findById(id);
        if (report == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "Plan report not found"));
        }
        if (!planReportService.canAccess(report, getUserId(authentication), getRole(authentication))) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("error", "Forbidden"));
        }
        try {
            planReportService.delete(id);
            return ResponseEntity.ok(Map.of("success", true));
        } catch (IllegalStateException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    private Long getUserId(Authentication authentication) {
        return authentication != null ? (Long) authentication.getPrincipal() : null;
    }

    private String getRole(Authentication authentication) {
        return authentication != null ?
                authentication.getAuthorities().stream().findFirst()
                        .map(a -> a.getAuthority().replace("ROLE_", "").toLowerCase())
                        .orElse("general") : "general";
    }
}
