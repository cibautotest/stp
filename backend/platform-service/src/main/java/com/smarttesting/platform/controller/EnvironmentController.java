package com.smarttesting.platform.controller;

import com.smarttesting.platform.entity.Environment;
import com.smarttesting.platform.service.EnvironmentService;
import com.smarttesting.platform.service.ProjectService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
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
import javax.validation.constraints.NotBlank;
import javax.validation.constraints.Size;
import java.util.List;
import java.util.Map;

@Tag(name = "Environments", description = "Project test environments (variable tables)")
@RestController
@RequestMapping("/api/platform/environments")
@Validated
public class EnvironmentController {

    @Resource
    private EnvironmentService environmentService;

    @Resource
    private ProjectService projectService;

    @Operation(summary = "List environments of a project")
    @GetMapping
    public ResponseEntity<List<Environment>> list(
            @Parameter(description = "Project ID", required = true) @NotBlank @Size(max = 64) @RequestParam String projectId) {
        return ResponseEntity.ok(environmentService.listByProject(projectId));
    }

    @Operation(summary = "Create environment")
    @PostMapping
    public ResponseEntity<?> create(@Parameter(description = "Environment payload") @Valid @RequestBody Environment environment) {
        if (environment.getProjectId() == null || projectService.getById(environment.getProjectId()) == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "Project not found"));
        }
        try {
            return ResponseEntity.status(HttpStatus.CREATED).body(environmentService.createEnvironment(environment));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @Operation(summary = "Update environment")
    @PutMapping("/{id}")
    public ResponseEntity<?> update(@Parameter(description = "Environment ID") @Size(max = 64) @PathVariable String id,
                                    @Parameter(description = "Environment payload") @Valid @RequestBody Environment environment) {
        environment.setId(id);
        if (environmentService.getById(id) == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "Environment not found"));
        }
        try {
            return ResponseEntity.ok(environmentService.updateEnvironment(environment));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @Operation(summary = "Add one top-level variable to an environment")
    @PostMapping("/{id}/variables")
    public ResponseEntity<?> addVariable(@Parameter(description = "Environment ID") @Size(max = 64) @PathVariable String id,
                                          @Valid @RequestBody VariableRequest body) {
        if (environmentService.getById(id) == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "Environment not found"));
        }
        try {
            return ResponseEntity.ok(environmentService.putVariable(id, body.getName(), body.getValue(), body.getSource()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @lombok.Data
    public static class VariableRequest {
        @javax.validation.constraints.NotBlank
        @Size(max = 128)
        private String name;
        @Size(max = 4000)
        private String value;
        /** 来源：manual（默认）/ import / plugin */
        @Size(max = 20)
        private String source;
    }

    @Operation(summary = "Delete environment")
    @DeleteMapping("/{id}")
    public ResponseEntity<?> delete(@Parameter(description = "Environment ID") @Size(max = 64) @PathVariable String id) {
        if (environmentService.getById(id) == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "Environment not found"));
        }
        environmentService.deleteEnvironment(id);
        return ResponseEntity.noContent().build();
    }
}
