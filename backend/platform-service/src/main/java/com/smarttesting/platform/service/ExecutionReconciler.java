package com.smarttesting.platform.service;

import com.smarttesting.platform.entity.ExecutionJob;
import com.smarttesting.platform.entity.ExecutionNode;
import com.smarttesting.platform.mapper.ExecutionJobMapper;
import com.smarttesting.platform.mapper.ExecutionNodeMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.time.Duration;
import java.time.LocalDateTime;

/**
 * 执行作业对账（每 15 秒）：
 * <ul>
 *   <li>节点失联：作业所在节点的最近心跳超过 60 秒 → 作业与未完成用例置失败</li>
 *   <li>派发未启动：已派发超过 2 分钟没有 STARTED → 回到队列，等待其他节点领取</li>
 * </ul>
 * 作业丢失（节点在线但心跳不再上报该作业）在心跳处理里按连续次数判定，见 {@link ExecutionJobStateService#onHeartbeat}。
 * 计数与时间都存在数据库里，平台重启不丢。
 */
@Service
public class ExecutionReconciler {

    private static final Logger log = LoggerFactory.getLogger(ExecutionReconciler.class);
    static final Duration START_GRACE = Duration.ofMinutes(2);
    static final Duration HEARTBEAT_TIMEOUT = Duration.ofSeconds(60);

    @Resource
    private ExecutionJobMapper executionJobMapper;

    @Resource
    private ExecutionNodeMapper executionNodeMapper;

    @Resource
    private ExecutionJobStateService executionJobStateService;

    @Scheduled(fixedDelay = 15000)
    public void reconcile() {
        int changed = reconcileOnce();
        if (changed > 0) {
            log.info("[Reconciler] 对账处理了 {} 个作业", changed);
        }
    }

    /** 执行一轮对账，返回状态发生变化的作业数 */
    public int reconcileOnce() {
        int changed = 0;
        LocalDateTime now = LocalDateTime.now();
        for (ExecutionJob job : executionJobMapper.selectUnfinished()) {
            // 没有节点信息的作业：排队中的正常等待；本地执行机链路的批次记录不参与对账
            if (job.getNodeId() == null) continue;
            ExecutionNode node = executionNodeMapper.selectById(job.getNodeId());
            if (isUnreachable(node, now)) {
                log.warn("[Reconciler] 执行节点失联: jobId={}, nodeId={}, nodeStatus={}",
                        job.getId(), job.getNodeId(), node == null ? null : node.getStatus());
                if (executionJobStateService.failJob(job, ExecutionJobStateService.REASON_NODE_LOST)) changed++;
                continue;
            }
            if (ExecutionJob.STATUS_DISPATCHED.equals(job.getStatus()) && job.getDispatchedAt() != null
                    && job.getDispatchedAt().plus(START_GRACE).isBefore(now)) {
                if (Integer.valueOf(1).equals(job.getCancelRequested())) {
                    // 派发后一直没启动的作业被取消：没有节点会上报结束，直接终结
                    if (executionJobStateService.finishJob(job, ExecutionJob.STATUS_CANCELLED,
                            ExecutionJobStateService.REASON_CANCELLED, ExecutionJobStateService.REASON_CANCELLED)) changed++;
                } else if (executionJobMapper.requeue(job.getId()) == 1) {
                    changed++;
                    log.warn("[Reconciler] 派发后 2 分钟未启动，作业回到队列: jobId={}, nodeId={}", job.getId(), job.getNodeId());
                }
            }
        }
        return changed;
    }

    /**
     * 节点不存在或心跳超过 60 秒视为失联。
     * 不看状态字段：状态由"心跳超时置离线"派生，平台重启后会出现"节点已被长轮询领走作业、状态还来不及回到在线"的瞬时情况，
     * 以最近心跳时间为准才准确；已禁用的节点只要 agent 还在心跳，也不影响其运行中的作业。
     */
    static boolean isUnreachable(ExecutionNode node, LocalDateTime now) {
        return node == null
                || node.getLastHeartbeatAt() == null
                || node.getLastHeartbeatAt().plus(HEARTBEAT_TIMEOUT).isBefore(now);
    }
}
