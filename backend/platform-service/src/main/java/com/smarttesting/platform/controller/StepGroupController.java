package com.smarttesting.platform.controller;

import com.smarttesting.platform.entity.StepGroup;
import com.smarttesting.platform.service.StepGroupService;
import io.swagger.v3.oas.annotations.Operation;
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
import java.util.Map;

@RestController
@RequestMapping("/api/platform/step-groups")
@Tag(name = "Step Groups", description = "Project-level reusable step group asset APIs")
@Validated
public class StepGroupController {

    @Resource
    private StepGroupService stepGroupService;

    private Long userId(Authentication authentication) {
        return authentication != null ? (Long) authentication.getPrincipal() : null;
    }

    @Operation(summary = "List step groups by project")
    @GetMapping
    public ResponseEntity<?> list(@Size(max = 64) @RequestParam String projectId) {
        return ResponseEntity.ok(stepGroupService.listByProject(projectId));
    }

    @Operation(summary = "Get a step group")
    @GetMapping("/{id}")
    public ResponseEntity<?> get(@Size(max = 64) @PathVariable String id) {
        StepGroup group = stepGroupService.getById(id);
        if (group == null) return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "步骤组资产不存在"));
        return ResponseEntity.ok(group);
    }

    @Operation(summary = "Create a step group")
    @PostMapping
    public ResponseEntity<?> create(@Valid @RequestBody StepGroup group, Authentication authentication) {
        try {
            stepGroupService.createGroup(group, userId(authentication));
            return ResponseEntity.status(HttpStatus.CREATED).body(group);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @Operation(summary = "Update a step group (auto version snapshot)")
    @PutMapping("/{id}")
    public ResponseEntity<?> update(@Size(max = 64) @PathVariable String id,
                                    @Valid @RequestBody StepGroup group, Authentication authentication) {
        try {
            group.setId(id);
            stepGroupService.updateGroup(group, userId(authentication));
            return ResponseEntity.ok(stepGroupService.getById(id));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @Operation(summary = "Delete a step group (guarded when referenced)")
    @DeleteMapping("/{id}")
    public ResponseEntity<?> delete(@Size(max = 64) @PathVariable String id) {
        try {
            stepGroupService.deleteGroup(id);
            return ResponseEntity.noContent().build();
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @Operation(summary = "List version snapshots")
    @GetMapping("/{id}/versions")
    public ResponseEntity<?> versions(@Size(max = 64) @PathVariable String id) {
        return ResponseEntity.ok(stepGroupService.versions(id));
    }

    @Operation(summary = "Rollback to a version (creates a new version from old snapshot)")
    @PostMapping("/{id}/rollback")
    public ResponseEntity<?> rollback(@Size(max = 64) @PathVariable String id,
                                      @RequestBody Map<String, Object> body, Authentication authentication) {
        try {
            int version = Integer.parseInt(String.valueOf(body.get("version")));
            stepGroupService.rollback(id, version, userId(authentication));
            return ResponseEntity.ok(stepGroupService.getById(id));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @Operation(summary = "Referencing cases impact list")
    @GetMapping("/{id}/impact")
    public ResponseEntity<?> impact(@Size(max = 64) @PathVariable String id) {
        try {
            return ResponseEntity.ok(stepGroupService.impact(id));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @Operation(summary = "Fork a step group to another project (pure copy)")
    @PostMapping("/{id}/fork")
    public ResponseEntity<?> fork(@Size(max = 64) @PathVariable String id,
                                  @RequestBody Map<String, String> body, Authentication authentication) {
        try {
            StepGroup copy = stepGroupService.fork(id, body.get("targetProjectId"), userId(authentication));
            return ResponseEntity.status(HttpStatus.CREATED).body(copy);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
}