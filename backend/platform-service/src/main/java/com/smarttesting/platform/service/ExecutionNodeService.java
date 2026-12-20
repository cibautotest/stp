package com.smarttesting.platform.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smarttesting.platform.entity.ExecutionNode;
import com.smarttesting.platform.mapper.ExecutionNodeMapper;
import com.smarttesting.platform.model.node.NodeCreateRequest;
import com.smarttesting.platform.model.node.NodeCreateResponse;
import com.smarttesting.platform.model.node.NodeHeartbeatRequest;
import com.smarttesting.platform.model.node.NodeHeartbeatResponse;
import com.smarttesting.platform.model.node.NodeResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 执行节点登记：创建并生成凭证、心跳登记、心跳超时置离线、启用 / 禁用。
 * 作业派发见 JobQueueService，状态账本见 ExecutionJobStateService；本类维护节点自身状态。
 */
@Service
public class ExecutionNodeService {

    private static final Logger log = LoggerFactory.getLogger(ExecutionNodeService.class);
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int TOKEN_BYTES = 32;
    private static final Duration OFFLINE_AFTER = Duration.ofSeconds(60);
    private static final int DEFAULT_MAX_CONCURRENT = 2;

    public static final String STATUS_ONLINE = "ONLINE";
    public static final String STATUS_OFFLINE = "OFFLINE";
    public static final String STATUS_DISABLED = "DISABLED";

    @Resource
    private ExecutionNodeMapper executionNodeMapper;

    @Resource
    private ExecutionJobStateService executionJobStateService;

    @Resource
    private JobQueueService jobQueueService;

    /** 创建节点并生成凭证；凭证只在创建响应里返回一次 */
    public NodeCreateResponse createNode(NodeCreateRequest request) {
        byte[] bytes = new byte[TOKEN_BYTES];
        RANDOM.nextBytes(bytes);
        StringBuilder token = new StringBuilder(TOKEN_BYTES * 2);
        for (byte b : bytes) token.append(String.format("%02x", b));

        ExecutionNode node = new ExecutionNode();
        node.setName(request.getName());
        node.setToken(token.toString());
        node.setMaxConcurrent(request.getMaxConcurrent() == null ? DEFAULT_MAX_CONCURRENT : request.getMaxConcurrent());
        node.setLabels(writeJson(request.getLabels() == null ? Collections.emptyMap() : request.getLabels()));
        node.setLocalImages("[]");
        node.setRunningJobIds("[]");
        node.setStatus(STATUS_OFFLINE);
        executionNodeMapper.insert(node);

        log.info("执行节点已创建: id={}, name={}", node.getId(), node.getName());
        return new NodeCreateResponse(node.getId(), node.getName(), token.toString(), node.getMaxConcurrent());
    }

    /** 节点列表（不含凭证），按创建时间倒序 */
    public List<NodeResponse> listNodes() {
        List<ExecutionNode> nodes = executionNodeMapper.selectList(
                new LambdaQueryWrapper<ExecutionNode>().orderByDesc(ExecutionNode::getCreatedAt));
        return nodes.stream().map(ExecutionNodeService::toResponse).collect(Collectors.toList());
    }

    public ExecutionNode getById(String id) {
        return executionNodeMapper.selectById(id);
    }

    /** 启用 / 禁用。禁用后节点不能领到新作业；启用后回到离线，等下一次心跳再上线 */
    public boolean setEnabled(String id, boolean enabled) {
        ExecutionNode node = executionNodeMapper.selectById(id);
        if (node == null) return false;
        node.setStatus(enabled ? STATUS_OFFLINE : STATUS_DISABLED);
        executionNodeMapper.updateById(node);
        log.info("执行节点{}: id={}, name={}", enabled ? "已启用" : "已禁用", id, node.getName());
        return true;
    }

    public ExecutionNode findByToken(String token) {
        if (token == null || token.isEmpty()) return null;
        return executionNodeMapper.selectOne(
                new LambdaQueryWrapper<ExecutionNode>().eq(ExecutionNode::getToken, token).last("LIMIT 1"));
    }

    /**
     * 心跳登记：按凭证识别节点，刷新容量、标签、本地镜像、运行中作业与最近心跳时间。
     * 已禁用的节点保持禁用。凭证无效返回 null。
     */
    public NodeHeartbeatResponse handleHeartbeat(String token, NodeHeartbeatRequest request) {
        ExecutionNode node = findByToken(token);
        if (node == null) return null;

        node.setAgentVersion(request.getAgentVersion());
        node.setDockerVersion(request.getDockerVersion());
        if (request.getCapacity() != null) {
            if (request.getCapacity().getMaxConcurrent() != null && request.getCapacity().getMaxConcurrent() > 0) {
                node.setMaxConcurrent(request.getCapacity().getMaxConcurrent());
            }
            node.setCapacityJson(writeJson(request.getCapacity()));
        }
        if (request.getLabels() != null) node.setLabels(writeJson(request.getLabels()));
        node.setLocalImages(writeJson(request.getImages() == null ? Collections.emptyList() : request.getImages()));
        node.setRunningJobIds(writeJson(request.getRunningJobIds() == null ? Collections.emptyList() : request.getRunningJobIds()));
        node.setLastHeartbeatAt(LocalDateTime.now());
        boolean backOnline = !STATUS_DISABLED.equals(node.getStatus()) && !STATUS_ONLINE.equals(node.getStatus());
        if (!STATUS_DISABLED.equals(node.getStatus())) {
            node.setStatus(STATUS_ONLINE);
        }
        executionNodeMapper.updateById(node);
        if (backOnline) {
            // 节点重新上线：唤醒等待中的长轮询（此前因节点没有空位或没有镜像而挂起）
            jobQueueService.wakeAll();
        }

        // 待取消作业 = 已请求取消的作业，以及节点仍在运行但平台已不认的作业（如节点重启后找回的容器）
        List<String> cancelJobIds = executionJobStateService.onHeartbeat(node, request.getRunningJobIds());
        return new NodeHeartbeatResponse(node.getId(),
                cancelJobIds == null ? Collections.emptyList() : cancelJobIds);
    }

    /** 超过 60 秒没有心跳的在线节点置为离线；返回更新的节点数 */
    @Scheduled(fixedDelay = 10000)
    public int markStaleNodesOffline() {
        LocalDateTime cutoff = LocalDateTime.now().minus(OFFLINE_AFTER);
        List<ExecutionNode> stale = executionNodeMapper.selectList(
                new LambdaQueryWrapper<ExecutionNode>()
                        .eq(ExecutionNode::getStatus, STATUS_ONLINE)
                        .lt(ExecutionNode::getLastHeartbeatAt, cutoff));
        for (ExecutionNode node : stale) {
            node.setStatus(STATUS_OFFLINE);
            node.setRunningJobIds("[]");
            executionNodeMapper.updateById(node);
            log.warn("执行节点心跳超时，已置为离线: id={}, name={}", node.getId(), node.getName());
        }
        return stale.size();
    }

    static NodeResponse toResponse(ExecutionNode node) {
        NodeResponse resp = new NodeResponse();
        resp.setId(node.getId());
        resp.setName(node.getName());
        resp.setMaxConcurrent(node.getMaxConcurrent());
        resp.setLabels(readJson(node.getLabels(), new TypeReference<java.util.Map<String, String>>() {}));
        resp.setStatus(node.getStatus());
        resp.setLocalImages(readJson(node.getLocalImages(), new TypeReference<List<String>>() {}));
        resp.setRunningJobIds(readJson(node.getRunningJobIds(), new TypeReference<List<String>>() {}));
        resp.setAgentVersion(node.getAgentVersion());
        resp.setDockerVersion(node.getDockerVersion());
        resp.setLastHeartbeatAt(node.getLastHeartbeatAt());
        resp.setCreatedAt(node.getCreatedAt());
        java.util.Map<String, Integer> capacity = node.getCapacityJson() == null ? null
                : readJson(node.getCapacityJson(), new TypeReference<java.util.Map<String, Integer>>() {});
        resp.setCpuCores(capacity == null ? null : capacity.get("cpuCores"));
        resp.setMemoryMb(capacity == null ? null : capacity.get("memoryMb"));
        return resp;
    }

    private static String writeJson(Object value) {
        try {
            return JSON.writeValueAsString(value);
        } catch (Exception e) {
            throw new IllegalStateException("节点数据序列化失败", e);
        }
    }

    private static <T> T readJson(String json, TypeReference<T> type) {
        if (json == null || json.isEmpty()) return null;
        try {
            return JSON.readValue(json, type);
        } catch (Exception e) {
            return null;
        }
    }
}
