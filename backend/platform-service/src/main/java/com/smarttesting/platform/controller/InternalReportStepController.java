package com.smarttesting.platform.controller;

import com.smarttesting.platform.model.ReportStepFinishRequest;
import com.smarttesting.platform.model.ReportStepPlanRequest;
import com.smarttesting.platform.model.ReportStepSnapshotRequest;
import com.smarttesting.platform.service.ReportStepService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.annotation.Resource;
import javax.validation.Valid;
import javax.validation.constraints.Min;
import javax.validation.constraints.Positive;
import java.util.Map;

/** 执行引擎内部接口：上报报告步骤计划、步骤结束（状态+截图）与终态快照对账 */
@RestController
@RequestMapping("/api/platform/internal/reports/{reportId}/steps")
@Tag(name = "Internal Report Steps", description = "Internal execution step reporting APIs")
@Validated
public class InternalReportStepController {

    private static final Logger log = LoggerFactory.getLogger(InternalReportStepController.class);

    @Value("${reports.upload-token}")
    private String uploadToken;

    @Resource
    private ReportStepService reportStepService;

    @Operation(summary = "Report step plan")
    @PostMapping("/plan")
    public ResponseEntity<?> plan(
            @Positive @PathVariable Long reportId,
            @RequestHeader(value = "X-Report-Upload-Token", required = false) String token,
            @Valid @RequestBody ReportStepPlanRequest body) {
        if (!authorized(token)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("error", "Invalid report upload token"));
        }
        try {
            int count = reportStepService.planSteps(reportId, body);
            return ResponseEntity.ok(Map.of("success", true, "count", count));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", e.getMessage()));
        } catch (Exception e) {
            log.error("[InternalStep] 步骤计划处理失败: reportId={}", reportId, e);
            return ResponseEntity.internalServerError().body(Map.of("error", e.getMessage()));
        }
    }

    @Operation(summary = "Report step finished (status + optional JPEG screenshot)")
    @PostMapping("/{index}/finish")
    public ResponseEntity<?> finish(
            @Positive @PathVariable Long reportId,
            @Min(0) @PathVariable Integer index,
            @RequestHeader(value = "X-Report-Upload-Token", required = false) String token,
            @Valid @RequestBody ReportStepFinishRequest body) {
        if (!authorized(token)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("error", "Invalid report upload token"));
        }
        try {
            boolean updated = reportStepService.finishStep(reportId, index, body);
            return ResponseEntity.ok(Map.of("success", true, "updated", updated));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", e.getMessage()));
        } catch (Exception e) {
            log.error("[InternalStep] 步骤结束处理失败: reportId={}, index={}", reportId, index, e);
            return ResponseEntity.internalServerError().body(Map.of("error", e.getMessage()));
        }
    }

    @Operation(summary = "Reconcile final step snapshot")
    @PostMapping("/snapshot")
    public ResponseEntity<?> snapshot(
            @Positive @PathVariable Long reportId,
            @RequestHeader(value = "X-Report-Upload-Token", required = false) String token,
            @Valid @RequestBody ReportStepSnapshotRequest body) {
        if (!authorized(token)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("error", "Invalid report upload token"));
        }
        try {
            int changed = reportStepService.applySnapshot(reportId, body);
            return ResponseEntity.ok(Map.of("success", true, "changed", changed));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", e.getMessage()));
        } catch (Exception e) {
            log.error("[InternalStep] 终态快照处理失败: reportId={}", reportId, e);
            return ResponseEntity.internalServerError().body(Map.of("error", e.getMessage()));
        }
    }

    private boolean authorized(String token) {
        return uploadToken != null && uploadToken.equals(token);
    }
}
