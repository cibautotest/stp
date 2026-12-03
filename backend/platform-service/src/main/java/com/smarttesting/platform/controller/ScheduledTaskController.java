package com.smarttesting.platform.controller;

import com.smarttesting.platform.model.ScheduledTaskOverview;
import com.smarttesting.platform.model.ScheduledTaskRequest;
import com.smarttesting.platform.model.ScheduledTaskRunView;
import com.smarttesting.platform.model.ScheduledTaskView;
import com.smarttesting.platform.service.ScheduledTaskOverviewService;
import com.smarttesting.platform.service.ScheduledTaskService;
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
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import javax.annotation.Resource;
import javax.validation.Valid;
import javax.validation.constraints.Size;
import java.util.List;
import java.util.Map;

@Tag(name = "Scheduled Tasks", description = "定时任务管理：用例集/测试计划按 cron 无人值守执行")
@RestController
@RequestMapping("/api/platform/schedule-tasks")
@Validated
public class ScheduledTaskController {

    @Resource
    private ScheduledTaskService scheduledTaskService;

    @Resource
    private ScheduledTaskOverviewService scheduledTaskOverviewService;

    @Operation(summary = "List scheduled tasks")
    @GetMapping
    public ResponseEntity<List<ScheduledTaskView>> list(
            @Parameter(description = "Project ID filter", schema = @Schema(maxLength = 64)) @Size(max = 64) @RequestParam(required = false) String projectId,
            Authentication authentication) {
        Long userId = userIdOf(authentication);
        String role = roleOf(authentication);
        try {
            if (projectId != null && !projectId.isBlank()) {
                return ResponseEntity.ok(scheduledTaskService.listByProject(projectId, userId, role));
            }
            return ResponseEntity.ok(scheduledTaskService.listWithAuth(userId, role));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().build();
        }
    }

    @Operation(summary = "Homepage board: running / upcoming / recent failed scheduled tasks")
    @GetMapping("/overview")
    public ResponseEntity<ScheduledTaskOverview> overview(Authentication authentication) {
        return ResponseEntity.ok(scheduledTaskOverviewService.overview(userIdOf(authentication), roleOf(authentication)));
    }

    @Operation(summary = "Preview cron expression (description + next fire times)")
    @GetMapping("/cron-preview")
    public ResponseEntity<?> cronPreview(
            @Parameter(description = "cron 表达式（5 段：分 时 日 月 周）") @RequestParam @Size(max = 64) String cronExpression,
            @Parameter(description = "预览条数，默认 5") @RequestParam(required = false) Integer count) {
        try {
            return ResponseEntity.ok(scheduledTaskService.previewCron(cronExpression, count == null ? 5 : count));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @Operation(summary = "Get scheduled task detail")
    @GetMapping("/{id}")
    public ResponseEntity<?> getById(@Parameter(description = "Task ID") @Size(max = 64) @PathVariable String id,
                                     Authentication authentication) {
        try {
            return ResponseEntity.ok(scheduledTaskService.getView(id, userIdOf(authentication), roleOf(authentication)));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", e.getMessage()));
        }
    }

    @Operation(summary = "Create scheduled task")
    @PostMapping
    public ResponseEntity<?> create(@Valid @RequestBody ScheduledTaskRequest body, Authentication authentication) {
        try {
            ScheduledTaskView created = scheduledTaskService.create(body, userIdOf(authentication), roleOf(authentication));
            return ResponseEntity.status(HttpStatus.CREATED).body(created);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @Operation(summary = "Update scheduled task")
    @PutMapping("/{id}")
    public ResponseEntity<?> update(@Size(max = 64) @PathVariable String id,
                                    @Valid @RequestBody ScheduledTaskRequest body,
                                    Authentication authentication) {
        try {
            return ResponseEntity.ok(scheduledTaskService.update(id, body, userIdOf(authentication), roleOf(authentication)));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @Operation(summary = "Delete scheduled task")
    @DeleteMapping("/{id}")
    public ResponseEntity<?> delete(@Size(max = 64) @PathVariable String id, Authentication authentication) {
        try {
            scheduledTaskService.delete(id, userIdOf(authentication), roleOf(authentication));
            return ResponseEntity.noContent().build();
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", e.getMessage()));
        }
    }

    @Operation(summary = "Enable / disable scheduled task")
    @PostMapping("/{id}/toggle")
    public ResponseEntity<?> toggle(@Size(max = 64) @PathVariable String id,
                                    @RequestParam boolean enabled,
                                    Authentication authentication) {
        try {
            return ResponseEntity.ok(scheduledTaskService.toggle(id, enabled, userIdOf(authentication), roleOf(authentication)));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", e.getMessage()));
        }
    }

    @Operation(summary = "Run scheduled task once now (does not affect cron schedule)")
    @PostMapping("/{id}/run")
    public ResponseEntity<?> runNow(@Size(max = 64) @PathVariable String id, Authentication authentication) {
        try {
            ScheduledTaskRunView run = scheduledTaskService.runNow(id, userIdOf(authentication), roleOf(authentication));
            return ResponseEntity.status(HttpStatus.ACCEPTED).body(run);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", e.getMessage()));
        } catch (IllegalStateException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @Operation(summary = "List run history of a scheduled task")
    @GetMapping("/{id}/runs")
    public ResponseEntity<?> runs(@Size(max = 64) @PathVariable String id,
                                  @RequestParam(required = false, defaultValue = "20") Integer limit,
                                  Authentication authentication) {
        try {
            return ResponseEntity.ok(scheduledTaskService.listRuns(id, limit == null ? 20 : limit,
                    userIdOf(authentication), roleOf(authentication)));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", e.getMessage()));
        }
    }

    private Long userIdOf(Authentication authentication) {
        return authentication != null ? (Long) authentication.getPrincipal() : null;
    }

    private String roleOf(Authentication authentication) {
        return authentication != null
                ? authentication.getAuthorities().stream().findFirst()
                .map(a -> a.getAuthority().replace("ROLE_", "").toLowerCase())
                .orElse("general")
                : "general";
    }
}
