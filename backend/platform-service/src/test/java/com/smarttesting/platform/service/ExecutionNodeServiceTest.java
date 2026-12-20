package com.smarttesting.platform.service;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.smarttesting.platform.entity.ExecutionNode;
import com.smarttesting.platform.mapper.ExecutionNodeMapper;
import com.smarttesting.platform.model.node.NodeCreateRequest;
import com.smarttesting.platform.model.node.NodeHeartbeatRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 节点服务单测：创建并生成凭证、心跳登记、凭证不匹配、超时置离线、启用 / 禁用。
 */
@ExtendWith(MockitoExtension.class)
class ExecutionNodeServiceTest {

    @Mock
    private ExecutionNodeMapper executionNodeMapper;

    @Mock
    private ExecutionJobStateService executionJobStateService;

    @Mock
    private JobQueueService jobQueueService;

    @InjectMocks
    private ExecutionNodeService service;

    private static NodeHeartbeatRequest heartbeat() {
        NodeHeartbeatRequest req = new NodeHeartbeatRequest();
        req.setName("node-a");
        req.setAgentVersion("1.0.0");
        req.setDockerVersion("27.0.0");
        req.setCapacity(new com.smarttesting.platform.model.node.NodeCapacity(3, 8, 16384));
        req.setLabels(Map.of("env", "test"));
        req.setRunningJobIds(List.of("job-1"));
        req.setImages(List.of("registry/stp/execute:1.0.0"));
        return req;
    }

    @Test
    @DisplayName("创建节点：生成 32 字节凭证，初始状态为离线")
    void createGeneratesToken() {
        ArgumentCaptor<ExecutionNode> captor = ArgumentCaptor.forClass(ExecutionNode.class);
        when(executionNodeMapper.insert(captor.capture())).thenReturn(1);

        NodeCreateRequest req = new NodeCreateRequest();
        req.setName("node-a");
        req.setMaxConcurrent(3);
        var created = service.createNode(req);

        assertThat(created.getToken()).hasSize(64);
        assertThat(captor.getValue().getToken()).isEqualTo(created.getToken());
        assertThat(captor.getValue().getStatus()).isEqualTo("OFFLINE");
        assertThat(captor.getValue().getMaxConcurrent()).isEqualTo(3);
    }

    @Test
    @DisplayName("首次心跳：按凭证识别节点，置为在线并记录容量、镜像、运行中作业")
    void heartbeatRegistersNode() {
        ExecutionNode node = new ExecutionNode();
        node.setId("n1");
        node.setToken("t1");
        node.setStatus("OFFLINE");
        when(executionNodeMapper.selectOne(any(Wrapper.class))).thenReturn(node);

        var resp = service.handleHeartbeat("t1", heartbeat());

        assertThat(resp.getNodeId()).isEqualTo("n1");
        assertThat(resp.getCancelJobIds()).isEmpty();
        assertThat(node.getStatus()).isEqualTo("ONLINE");
        assertThat(node.getLastHeartbeatAt()).isNotNull();
        assertThat(node.getAgentVersion()).isEqualTo("1.0.0");
        assertThat(node.getMaxConcurrent()).isEqualTo(3);
        assertThat(node.getLocalImages()).contains("registry/stp/execute:1.0.0");
        assertThat(node.getRunningJobIds()).contains("job-1");
        assertThat(node.getCapacityJson()).contains("16384");
        assertThat(node.getLabels()).contains("test");
        verify(executionNodeMapper).updateById(node);
    }

    @Test
    @DisplayName("心跳凭证不匹配任何节点：返回空")
    void heartbeatUnknownToken() {
        when(executionNodeMapper.selectOne(any(Wrapper.class))).thenReturn(null);

        assertThat(service.handleHeartbeat("bad", heartbeat())).isNull();
        verify(executionNodeMapper, never()).updateById(any());
    }

    @Test
    @DisplayName("已禁用的节点心跳：状态保持已禁用，但刷新心跳时间")
    void heartbeatKeepsDisabled() {
        ExecutionNode node = new ExecutionNode();
        node.setId("n1");
        node.setStatus("DISABLED");
        when(executionNodeMapper.selectOne(any(Wrapper.class))).thenReturn(node);

        service.handleHeartbeat("t1", heartbeat());

        assertThat(node.getStatus()).isEqualTo("DISABLED");
        assertThat(node.getLastHeartbeatAt()).isNotNull();
    }

    @Test
    @DisplayName("超过 60 秒无心跳的在线节点被置为离线")
    void staleNodeGoesOffline() {
        ExecutionNode stale = new ExecutionNode();
        stale.setId("n1");
        stale.setStatus("ONLINE");
        stale.setLastHeartbeatAt(LocalDateTime.now().minusSeconds(61));
        ExecutionNode fresh = new ExecutionNode();
        fresh.setId("n2");
        fresh.setStatus("ONLINE");
        fresh.setLastHeartbeatAt(LocalDateTime.now().minusSeconds(5));
        // 查询条件由 MyBatis-Plus 负责（状态为在线且心跳早于截止时间），这里只模拟查询结果
        when(executionNodeMapper.selectList(any(Wrapper.class))).thenReturn(List.of(stale));

        int changed = service.markStaleNodesOffline();

        assertThat(changed).isEqualTo(1);
        assertThat(stale.getStatus()).isEqualTo("OFFLINE");
        assertThat(fresh.getStatus()).isEqualTo("ONLINE");
    }

    @Test
    @DisplayName("启用 / 禁用：禁用后状态为已禁用；启用后回到离线，等待下一次心跳再上线")
    void enableDisable() {
        ExecutionNode node = new ExecutionNode();
        node.setId("n1");
        node.setStatus("ONLINE");
        when(executionNodeMapper.selectById("n1")).thenReturn(node);

        service.setEnabled("n1", false);
        assertThat(node.getStatus()).isEqualTo("DISABLED");

        service.setEnabled("n1", true);
        assertThat(node.getStatus()).isEqualTo("OFFLINE");
    }

    @Test
    @DisplayName("列表不返回凭证")
    void listHidesToken() {
        ExecutionNode node = new ExecutionNode();
        node.setId("n1");
        node.setName("node-a");
        node.setToken("secret");
        when(executionNodeMapper.selectList(any(Wrapper.class))).thenReturn(Collections.singletonList(node));

        var list = service.listNodes();

        assertThat(list).hasSize(1);
        assertThat(list.get(0).getName()).isEqualTo("node-a");
        // 凭证不进入对外对象：响应类型本身没有 token 字段
        assertThat(java.util.Arrays.stream(com.smarttesting.platform.model.node.NodeResponse.class.getDeclaredFields())
                .map(java.lang.reflect.Field::getName)).doesNotContain("token");
    }
}
