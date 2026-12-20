package com.smarttesting.platform.controller;

import com.smarttesting.platform.entity.EngineImageVersion;
import com.smarttesting.platform.model.node.EngineImagePublishRequest;
import com.smarttesting.platform.model.node.NodeCreateRequest;
import com.smarttesting.platform.model.node.NodeCreateResponse;
import com.smarttesting.platform.model.node.NodeResponse;
import com.smarttesting.platform.service.EngineImageService;
import com.smarttesting.platform.service.ExecutionNodeService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.annotation.Resource;
import javax.validation.Valid;
import java.util.List;
import java.util.Map;

/**
 * 执行节点管理接口（sysadmin）：创建节点（凭证仅返回一次）、节点列表、启用 / 禁用、配置执行引擎镜像与历史。
 */
@RestController
@RequestMapping("/api/platform/nodes")
@Tag(name = "Execution Nodes", description = "Managed execution node administration")
@Validated
public class ExecutionNodeController {

    @Resource
    private ExecutionNodeService executionNodeService;

    @Resource
    private EngineImageService engineImageService;

    @Operation(summary = "创建执行节点，返回节点凭证（仅此一次）")
    @PreAuthorize("hasRole('SYSADMIN')")
    @PostMapping
    public ResponseEntity<NodeCreateResponse> create(@Valid @RequestBody NodeCreateRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(executionNodeService.createNode(request));
    }

    @Operation(summary = "节点列表（不含凭证）")
    @GetMapping
    public ResponseEntity<List<NodeResponse>> list() {
        return ResponseEntity.ok(executionNodeService.listNodes());
    }

    @Operation(summary = "启用或禁用节点")
    @PreAuthorize("hasRole('SYSADMIN')")
    @PutMapping("/{id}/enabled")
    public ResponseEntity<?> setEnabled(@PathVariable String id, @RequestBody Map<String, Boolean> body) {
        Boolean enabled = body == null ? null : body.get("enabled");
        if (enabled == null) return ResponseEntity.badRequest().body(Map.of("error", "enabled is required"));
        if (!executionNodeService.setEnabled(id, enabled)) return ResponseEntity.notFound().build();
        return ResponseEntity.ok(Map.of("success", true));
    }

    @Operation(summary = "配置执行引擎镜像（设为当前执行镜像）")
    @PreAuthorize("hasRole('SYSADMIN')")
    @PostMapping("/engine-images")
    public ResponseEntity<?> publishImage(@Valid @RequestBody EngineImagePublishRequest request, Authentication authentication) {
        Long userId = authentication != null ? (Long) authentication.getPrincipal() : null;
        try {
            return ResponseEntity.status(HttpStatus.CREATED).body(engineImageService.publish(
                    request.getImage(), request.getVersion(), request.getRemark(), userId));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @Operation(summary = "执行引擎镜像历史（新的在前，isCurrent 标记当前镜像）")
    @GetMapping("/engine-images")
    public ResponseEntity<List<EngineImageVersion>> imageHistory() {
        return ResponseEntity.ok(engineImageService.history());
    }
}
