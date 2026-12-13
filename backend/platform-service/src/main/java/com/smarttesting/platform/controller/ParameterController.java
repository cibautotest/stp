package com.smarttesting.platform.controller;

import com.smarttesting.platform.model.ParameterResolveRequest;
import com.smarttesting.platform.service.ParameterService;
import com.smarttesting.platform.service.ProjectService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.annotation.Resource;
import javax.validation.Valid;
import java.util.Map;

@Tag(name = "Parameters", description = "Placeholder resolution for editors and execution dialogs")
@RestController
@RequestMapping("/api/platform/params")
@Validated
public class ParameterController {

    @Resource
    private ParameterService parameterService;

    @Resource
    private ProjectService projectService;

    @Operation(summary = "Resolve placeholders", description = "Resolve each ${path} in texts to its value and source: override > environment.")
    @PostMapping("/resolve")
    public ResponseEntity<?> resolve(@Valid @RequestBody ParameterResolveRequest request) {
        if (projectService.getById(request.getProjectId()) == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "Project not found"));
        }
        try {
            return ResponseEntity.ok(parameterService.resolveForProject(
                    request.getProjectId(), request.getEnvironmentId(), null, request.getCaseVariables(), request.getTexts()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
}
