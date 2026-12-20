package com.smarttesting.platform.service;

import com.smarttesting.platform.entity.ExecutionJob;
import com.smarttesting.platform.entity.ExecutionNode;
import com.smarttesting.platform.mapper.ExecutionJobMapper;
import com.smarttesting.platform.mapper.ExecutionNodeMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 执行作业对账单测（design D9）：节点失联、派发未启动、派发未启动且已取消、健康作业不受影响。
 */
@ExtendWith(MockitoExtension.class)
class ExecutionReconcilerTest {

    @Mock private ExecutionJobMapper executionJobMapper;
    @Mock private ExecutionNodeMapper executionNodeMapper;
    @Mock private ExecutionJobStateService executionJobStateService;

    @InjectMocks
    private ExecutionReconciler reconciler;

    private static ExecutionJob dispatched(String id, String nodeId, int minutesAgo) {
        ExecutionJob job = new ExecutionJob();
        job.setId(id);
        job.setStatus(ExecutionJob.STATUS_DISPATCHED);
        job.setNodeId(nodeId);
        job.setDispatchedAt(LocalDateTime.now().minusMinutes(minutesAgo));
        job.setCancelRequested(0);
        return job;
    }

    private static ExecutionNode node(String status, int heartbeatSecondsAgo) {
        ExecutionNode node = new ExecutionNode();
        node.setId("n1");
        node.setStatus(status);
        node.setLastHeartbeatAt(LocalDateTime.now().minusSeconds(heartbeatSecondsAgo));
        return node;
    }

    @Test
    @DisplayName("U7-节点失联 作业所在节点离线（心跳超过 60 秒）：作业与未完成记录置失败")
    void offlineNodeFailsJob() {
        ExecutionJob job = dispatched("j1", "n1", 1);
        when(executionJobMapper.selectUnfinished()).thenReturn(List.of(job));
        when(executionNodeMapper.selectById("n1")).thenReturn(node(ExecutionNodeService.STATUS_OFFLINE, 90));
        when(executionJobStateService.failJob(job, ExecutionJobStateService.REASON_NODE_LOST)).thenReturn(true);

        assertThat(reconciler.reconcileOnce()).isEqualTo(1);
        verify(executionJobMapper, never()).requeue(anyString());
    }

    @Test
    @DisplayName("U7-节点失联 以最近心跳时间为准：状态仍为在线但心跳超过 60 秒，同样按失联处理")
    void staleHeartbeatFailsJob() {
        ExecutionJob job = dispatched("j1", "n1", 1);
        when(executionJobMapper.selectUnfinished()).thenReturn(List.of(job));
        when(executionNodeMapper.selectById("n1")).thenReturn(node(ExecutionNodeService.STATUS_ONLINE, 75));
        when(executionJobStateService.failJob(job, ExecutionJobStateService.REASON_NODE_LOST)).thenReturn(true);

        assertThat(reconciler.reconcileOnce()).isEqualTo(1);
    }

    @Test
    @DisplayName("状态仍是离线但心跳是新的（平台重启后、长轮询先于心跳到达）：不算失联，作业继续")
    void offlineStatusWithFreshHeartbeatIsReachable() {
        ExecutionJob job = dispatched("j1", "n1", 1);
        when(executionJobMapper.selectUnfinished()).thenReturn(List.of(job));
        when(executionNodeMapper.selectById("n1")).thenReturn(node(ExecutionNodeService.STATUS_OFFLINE, 3));

        assertThat(reconciler.reconcileOnce()).isEqualTo(0);
        verify(executionJobStateService, never()).failJob(org.mockito.ArgumentMatchers.any(), anyString());
    }

    @Test
    @DisplayName("U7-派发未启动 已派发超过 2 分钟没有 STARTED：回到队列")
    void staleDispatchIsRequeued() {
        ExecutionJob job = dispatched("j1", "n1", 3);
        when(executionJobMapper.selectUnfinished()).thenReturn(List.of(job));
        when(executionNodeMapper.selectById("n1")).thenReturn(node(ExecutionNodeService.STATUS_ONLINE, 5));
        when(executionJobMapper.requeue("j1")).thenReturn(1);

        assertThat(reconciler.reconcileOnce()).isEqualTo(1);
        verify(executionJobStateService, never()).failJob(org.mockito.ArgumentMatchers.any(), anyString());
    }

    @Test
    @DisplayName("U7-取消 派发未启动且已请求取消：没有节点会上报结束，直接按已取消终结")
    void staleDispatchWithCancelIsCancelled() {
        ExecutionJob job = dispatched("j1", "n1", 3);
        job.setCancelRequested(1);
        when(executionJobMapper.selectUnfinished()).thenReturn(List.of(job));
        when(executionNodeMapper.selectById("n1")).thenReturn(node(ExecutionNodeService.STATUS_ONLINE, 5));
        when(executionJobStateService.finishJob(eq(job), eq(ExecutionJob.STATUS_CANCELLED), anyString(), anyString())).thenReturn(true);

        assertThat(reconciler.reconcileOnce()).isEqualTo(1);
        verify(executionJobMapper, never()).requeue(anyString());
    }

    @Test
    @DisplayName("健康作业：节点在线、刚派发，不做任何处理；排队中没有节点的作业跳过")
    void healthyJobsAreUntouched() {
        ExecutionJob fresh = dispatched("j1", "n1", 1);
        ExecutionJob queued = new ExecutionJob();
        queued.setId("j2");
        queued.setStatus(ExecutionJob.STATUS_QUEUED);
        when(executionJobMapper.selectUnfinished()).thenReturn(List.of(queued, fresh));
        when(executionNodeMapper.selectById("n1")).thenReturn(node(ExecutionNodeService.STATUS_ONLINE, 5));

        assertThat(reconciler.reconcileOnce()).isEqualTo(0);
        verify(executionJobMapper, never()).requeue(anyString());
        verify(executionNodeMapper, never()).selectById(null);
    }
}
