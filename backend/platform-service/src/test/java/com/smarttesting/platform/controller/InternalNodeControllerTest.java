package com.smarttesting.platform.controller;

import com.smarttesting.platform.model.node.NodeHeartbeatRequest;
import com.smarttesting.platform.service.ExecutionNodeService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.context.request.async.DeferredResult;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 节点内部接口单测：凭证校验（401）、心跳登记、长轮询挂起 / 领取、事件上报交给账本。
 */
@ExtendWith(MockitoExtension.class)
class InternalNodeControllerTest {

    @Mock
    private ExecutionNodeService executionNodeService;

    @Mock
    private com.smarttesting.platform.service.JobQueueService jobQueueService;

    @Mock
    private com.smarttesting.platform.service.ExecutionJobStateService executionJobStateService;

    @InjectMocks
    private InternalNodeController controller;

    @BeforeEach
    void setUp() {
        // 单测里把长轮询挂起时间缩短，避免等待 25 秒
        ReflectionTestUtils.setField(controller, "pollTimeoutMs", 50L);
    }

    @Test
    @DisplayName("心跳未带凭证：401，且不登记")
    void heartbeatWithoutToken() {
        NodeHeartbeatRequest req = new NodeHeartbeatRequest();
        req.setName("node-a");

        ResponseEntity<?> resp = controller.heartbeat(null, req);

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        verify(executionNodeService, never()).handleHeartbeat(anyString(), any());
    }

    @Test
    @DisplayName("心跳凭证无效：401")
    void heartbeatInvalidToken() {
        NodeHeartbeatRequest req = new NodeHeartbeatRequest();
        req.setName("node-a");
        when(executionNodeService.handleHeartbeat(eq("bad"), any())).thenReturn(null);

        ResponseEntity<?> resp = controller.heartbeat("bad", req);

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    @DisplayName("有效凭证心跳：返回 nodeId，本变更中无目标镜像、无待取消作业")
    void heartbeatRegisters() {
        NodeHeartbeatRequest req = new NodeHeartbeatRequest();
        req.setName("node-a");
        req.setCapacity(new com.smarttesting.platform.model.node.NodeCapacity(2, 4, 8192));
        when(executionNodeService.handleHeartbeat(eq("t1"), any()))
                .thenReturn(new com.smarttesting.platform.model.node.NodeHeartbeatResponse("n1",
                        java.util.Collections.emptyList()));

        ResponseEntity<?> resp = controller.heartbeat("t1", req);

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
        com.smarttesting.platform.model.node.NodeHeartbeatResponse body =
                (com.smarttesting.platform.model.node.NodeHeartbeatResponse) resp.getBody();
        assertThat(body.getNodeId()).isEqualTo("n1");
        assertThat(body.getCancelJobIds()).isEmpty();
    }

    @Test
    @DisplayName("长轮询：节点登记为等待者，无作业时请求保持挂起（到时后返回 204 由接口实测覆盖）")
    void pollWaitsWhenNoJob() {
        when(executionNodeService.findByToken("t1")).thenReturn(new com.smarttesting.platform.entity.ExecutionNode());

        DeferredResult<ResponseEntity<?>> result = controller.poll("t1");

        verify(jobQueueService).register(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.same(result));
        assertThat(result.hasResult()).isFalse();
    }

    @Test
    @DisplayName("长轮询：有作业可领取时立即返回 200 与作业载荷")
    void pollReturnsJobImmediately() {
        com.smarttesting.platform.entity.ExecutionNode node = new com.smarttesting.platform.entity.ExecutionNode();
        node.setId("n1");
        when(executionNodeService.findByToken("t1")).thenReturn(node);
        com.smarttesting.platform.model.node.NodeJobPayload payload =
                new com.smarttesting.platform.model.node.NodeJobPayload("job-1", "img:1", 1200, Map.of(), Map.of());
        org.mockito.Mockito.doAnswer(invocation -> {
            DeferredResult<ResponseEntity<?>> result = invocation.getArgument(1);
            result.setResult(ResponseEntity.ok(payload));
            return null;
        }).when(jobQueueService).register(org.mockito.ArgumentMatchers.same(node), org.mockito.ArgumentMatchers.any());

        DeferredResult<ResponseEntity<?>> result = controller.poll("t1");

        ResponseEntity<?> resp = (ResponseEntity<?>) result.getResult();
        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(resp.getBody()).isEqualTo(payload);
    }

    @Test
    @DisplayName("已禁用的节点长轮询：不挂起，立即返回 204")
    void pollDisabledReturnsImmediately() {
        com.smarttesting.platform.entity.ExecutionNode node = new com.smarttesting.platform.entity.ExecutionNode();
        node.setStatus(ExecutionNodeService.STATUS_DISABLED);
        when(executionNodeService.findByToken("t1")).thenReturn(node);

        DeferredResult<ResponseEntity<?>> result = controller.poll("t1");

        @SuppressWarnings("unchecked")
        ResponseEntity<Void> resp = (ResponseEntity<Void>) result.getResult();
        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
    }

    @Test
    @DisplayName("长轮询凭证无效：立即 401")
    void pollInvalidToken() {
        when(executionNodeService.findByToken("bad")).thenReturn(null);

        DeferredResult<ResponseEntity<?>> result = controller.poll("bad");

        ResponseEntity<?> resp = (ResponseEntity<?>) result.getResult();
        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    @DisplayName("事件上报：非法作业 ID 返回 400；不属于该节点的作业返回 404；合法事件返回成功并交给账本处理")
    void events() {
        com.smarttesting.platform.entity.ExecutionNode node = new com.smarttesting.platform.entity.ExecutionNode();
        node.setId("n1");
        when(executionNodeService.findByToken("t1")).thenReturn(node);
        Map<String, Object> event = Map.of("type", "EXITED", "exitCode", 0);

        ResponseEntity<?> bad = controller.jobEvent("t1", "a/b", event);
        assertThat(bad.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);

        when(executionJobStateService.handleEvent("missing", "n1", event)).thenReturn(false);
        assertThat(controller.jobEvent("t1", "missing", event).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);

        when(executionJobStateService.handleEvent("job-1", "n1", event)).thenReturn(true);
        assertThat(controller.jobEvent("t1", "job-1", event).getStatusCode()).isEqualTo(HttpStatus.OK);
    }
}
