package com.smarttesting.platform.controller;

import com.smarttesting.platform.entity.ExecutionNode;
import com.smarttesting.platform.model.node.NodeHeartbeatRequest;
import com.smarttesting.platform.model.node.NodeHeartbeatResponse;
import com.smarttesting.platform.service.ExecutionJobStateService;
import com.smarttesting.platform.service.ExecutionNodeService;
import com.smarttesting.platform.service.JobQueueService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.async.DeferredResult;

import javax.annotation.Resource;
import java.util.Collections;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 执行节点内部接口（agent 调用，免登录，校验请求头 X-Node-Token）。
 * 契约见 node-agent 的 design.md D3。平台到节点方向不发起任何请求：作业由节点长轮询领取，状态由节点心跳与事件上报。
 */
@RestController
@RequestMapping("/api/platform/internal/nodes")
@Tag(name = "Internal Nodes", description = "Execution node agent APIs (X-Node-Token)")
public class InternalNodeController {

    private static final Logger log = LoggerFactory.getLogger(InternalNodeController.class);
    private static final Pattern JOB_ID = Pattern.compile("[A-Za-z0-9_-]{1,128}");

    /** 长轮询最长挂起时间（毫秒），超过后返回 204 */
    private long pollTimeoutMs = 25_000L;

    @Resource
    private ExecutionNodeService executionNodeService;

    @Resource
    private JobQueueService jobQueueService;

    @Resource
    private ExecutionJobStateService executionJobStateService;

    @Operation(summary = "节点心跳")
    @PostMapping("/heartbeat")
    public ResponseEntity<?> heartbeat(
            @RequestHeader(value = "X-Node-Token", required = false) String token,
            @RequestBody NodeHeartbeatRequest request) {
        NodeHeartbeatResponse response = executionNodeService.handleHeartbeat(token, request);
        if (response == null) return unauthorized();
        return ResponseEntity.ok(response);
    }

    @Operation(summary = "长轮询领取作业：有空位时立即领取，否则挂起至多 25 秒后返回 204")
    @PostMapping("/poll")
    public DeferredResult<ResponseEntity<?>> poll(
            @RequestHeader(value = "X-Node-Token", required = false) String token) {
        DeferredResult<ResponseEntity<?>> result = new DeferredResult<>(pollTimeoutMs);
        ExecutionNode node = executionNodeService.findByToken(token);
        if (node == null) {
            result.setResult(ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Collections.singletonMap("error", "Invalid node token")));
            return result;
        }
        // 已禁用的节点不能领到新作业：不必挂起，直接返回无作业（心跳与事件上报仍被接受）
        if (ExecutionNodeService.STATUS_DISABLED.equals(node.getStatus())) {
            result.setResult(ResponseEntity.noContent().build());
            return result;
        }
        result.onTimeout(() -> result.setResult(ResponseEntity.noContent().build()));
        // 先登记再领取：登记之后入队 / 封口的作业会通过 wakeAll 唤醒本次长轮询
        JobQueueService.PollWaiter waiter = jobQueueService.register(node, result);
        result.onCompletion(() -> jobQueueService.forget(waiter));
        return result;
    }

    @Operation(summary = "作业事件上报")
    @PostMapping("/jobs/{jobId}/events")
    public ResponseEntity<?> jobEvent(
            @RequestHeader(value = "X-Node-Token", required = false) String token,
            @PathVariable String jobId,
            @RequestBody Map<String, Object> event) {
        ExecutionNode node = executionNodeService.findByToken(token);
        if (node == null) return unauthorized();
        if (!JOB_ID.matcher(jobId).matches()) {
            return ResponseEntity.badRequest().body(Collections.singletonMap("error", "Invalid job ID"));
        }
        if (!executionJobStateService.handleEvent(jobId, node.getId(), event)) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Collections.singletonMap("error", "Job not found on this node"));
        }
        log.info("执行节点作业事件: jobId={}, type={}, nodeId={}", jobId, event.get("type"), node.getId());
        return ResponseEntity.ok(Collections.singletonMap("success", true));
    }

    private static ResponseEntity<Map<String, String>> unauthorized() {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Collections.singletonMap("error", "Invalid node token"));
    }
}
