package com.smarttesting.platform.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smarttesting.platform.entity.ExecutionJob;
import com.smarttesting.platform.entity.ExecutionJobItem;
import com.smarttesting.platform.entity.ExecutionNode;
import com.smarttesting.platform.mapper.ExecutionJobItemMapper;
import com.smarttesting.platform.mapper.ExecutionJobMapper;
import com.smarttesting.platform.mapper.ExecutionNodeMapper;
import com.smarttesting.platform.mapper.ExecutionRecordMapper;
import com.smarttesting.platform.model.ExecuteRequest;
import com.smarttesting.platform.model.node.NodeJobPayload;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.async.DeferredResult;

import javax.annotation.Resource;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 平台侧作业队列：入队 / 封口 / 节点领取。
 * 领取发生在节点的长轮询里（节点有空位且具备作业要求的镜像版本时领取最早入队的作业）；
 * 平台到节点方向不发起任何请求。
 */
@Service
public class JobQueueService {

    private static final Logger log = LoggerFactory.getLogger(JobQueueService.class);
    /** 作业最大运行时长的固定余量（秒），加在各用例超时之和上 */
    static final int RUNTIME_MARGIN_SEC = 600;
    /** 合并报告在平台的文件标识前缀 */
    public static final String MERGED_REPORT_PREFIX = "batch-";
    private static final int CLAIM_SCAN_LIMIT = 20;

    @Resource
    private ExecutionJobMapper executionJobMapper;

    @Resource
    private ExecutionJobItemMapper executionJobItemMapper;

    @Resource
    private ExecutionRecordMapper executionRecordMapper;

    @Resource
    private ExecutionNodeMapper executionNodeMapper;

    @Resource
    private ObjectMapper objectMapper;

    /** 报告回传令牌，随作业下发给容器（与执行引擎校验的令牌一致） */
    @Value("${reports.upload-token}")
    private String uploadToken;

    /** 作业容器内可达的平台地址：容器里的 localhost 指向容器自己，Windows 用 host.docker.internal，Linux 用宿主机 IP */
    @Value("${execution.dispatch.platform-base-url:http://host.docker.internal:8081}")
    private String platformBaseUrl;

    /** 等待领取结果的长轮询 */
    private final Set<PollWaiter> waiting = ConcurrentHashMap.newKeySet();

    /** 一个挂起中的长轮询及其所属节点 */
    public static class PollWaiter {
        final ExecutionNode node;
        final DeferredResult<ResponseEntity<?>> result;
        final AtomicBoolean done = new AtomicBoolean(false);

        public PollWaiter(ExecutionNode node, DeferredResult<ResponseEntity<?>> result) {
            this.node = node;
            this.result = result;
        }

        /**
         * 尝试领取：领到作业则结束本次长轮询；没有可领的作业时保持挂起（等到超时返回 204，或被 wakeAll 再次唤醒）。
         * 返回本次是否领到作业。
         */
        public boolean tryClaim(JobQueueService queue) {
            if (!done.compareAndSet(false, true)) return false;
            NodeJobPayload payload = queue.claim(node);
            if (payload == null) {
                done.set(false);
                return false;
            }
            queue.waiting.remove(this);
            result.setResult(ResponseEntity.status(HttpStatus.OK).body(payload));
            return true;
        }
    }

    /** 批次使用的合并报告标识 */
    public static String mergedReportId(String batchId) {
        return MERGED_REPORT_PREFIX + batchId;
    }

    /**
     * 新建作业。batchId 非空时为批次作业（提交完所有用例后由 {@link #sealBatch} 封口），
     * 否则为单用例作业，立即封口。engineVersion 为空表示本地执行机链路的批次记录（仅用于收尾统计）。
     */
    public ExecutionJob createJob(String triggerType, String batchId, String planId, Integer expectedTotal,
                                  String projectId, Long userId, String engineVersion) {
        ExecutionJob job = new ExecutionJob();
        job.setId(newId());
        job.setTriggerType(triggerType);
        job.setBatchId(batchId);
        job.setPlanId(planId);
        job.setExpectedTotal(expectedTotal);
        job.setProjectId(projectId);
        job.setUserId(userId);
        // 本地执行机链路的批次没有平台侧生命周期，收尾统计时按"已完成"处理
        job.setStatus(engineVersion == null ? ExecutionJob.STATUS_SUCCESS : ExecutionJob.STATUS_QUEUED);
        job.setSealed(engineVersion == null ? 1 : 0);
        job.setEngineVersion(engineVersion);
        job.setItemCount(0);
        job.setMaxRuntimeSec(engineVersion == null ? 0 : RUNTIME_MARGIN_SEC);
        job.setMissedHeartbeats(0);
        job.setCancelRequested(0);
        job.setCreatedAt(LocalDateTime.now());
        executionJobMapper.insert(job);
        log.info("[JobQueue] 作业已创建: jobId={}, triggerType={}, batchId={}, engineVersion={}",
                job.getId(), triggerType, batchId, engineVersion);
        return job;
    }

    /** 批次作业：同一批次只有一个作业（批次内用例共用一个容器） */
    public ExecutionJob findBatchJob(String batchId) {
        if (batchId == null || batchId.isBlank()) return null;
        return executionJobMapper.selectOne(new com.baomidou.mybatisplus.core.conditions.query.QueryWrapper<ExecutionJob>()
                .eq("batch_id", batchId)
                .orderByDesc("created_at")
                .last("LIMIT 1"));
    }

    /** 往作业里追加一条用例；返回该用例在作业内的序号 */
    public int appendItem(ExecutionJob job, String executionId, ExecuteRequest request) {
        int seq = job.getItemCount() + 1;
        ExecutionJobItem item = new ExecutionJobItem();
        item.setJobId(job.getId());
        item.setSeq(seq);
        item.setExecutionId(executionId);
        Map<String, Object> json = objectMapper.convertValue(request, new TypeReference<LinkedHashMap<String, Object>>() {});
        json.put("executionId", executionId);
        try {
            item.setRequestJson(objectMapper.writeValueAsString(json));
        } catch (Exception e) {
            throw new IllegalStateException("执行请求序列化失败", e);
        }
        executionJobItemMapper.insert(item);

        job.setItemCount(seq);
        if (job.getEngineVersion() != null && request.getTimeout() != null && request.getTimeout() > 0) {
            job.setMaxRuntimeSec(job.getMaxRuntimeSec() + (int) (request.getTimeout() / 1000));
        }
        executionJobMapper.updateById(job);
        return seq;
    }

    /** 封口：封口后的作业才能被节点领取 */
    public void seal(ExecutionJob job) {
        job.setSealed(1);
        executionJobMapper.updateById(job);
        wakeAll();
    }

    /**
     * 本地批次占位作业（engineVersion 为空、status=SUCCESS、已封口）升级为平台批次作业：
     * 同批次存在本地成功记录、后续用例回退平台节点时原地复用同一作业记录，保留 planId/expectedTotal。
     */
    public ExecutionJob promoteLocalBatchJob(ExecutionJob job, String engineVersion) {
        job.setEngineVersion(engineVersion);
        job.setStatus(ExecutionJob.STATUS_QUEUED);
        job.setSealed(0);
        executionJobMapper.updateById(job);
        log.info("[JobQueue] 本地批次占位作业已升级为平台节点作业: jobId={}, batchId={}, engineVersion={}",
                job.getId(), job.getBatchId(), engineVersion);
        return job;
    }

    /** 批次提交完成后封口该批次的作业 */
    public void sealBatch(String batchId) {
        ExecutionJob job = findBatchJob(batchId);
        if (job == null || job.getEngineVersion() == null) return;
        seal(job);
    }

    /**
     * 节点领取作业：节点未被禁用且有空位时，领取最早入队的已封口作业。
     * 不再校验节点本地镜像；镜像缺失由节点启动容器失败并上报错误。
     * 领取用带状态条件的 UPDATE 完成，多节点并发时只有一个能领到。
     */
    public NodeJobPayload claim(ExecutionNode node) {
        if (node == null || ExecutionNodeService.STATUS_DISABLED.equals(node.getStatus())) return null;
        int running = executionJobMapper.selectActiveByNode(node.getId()).size();
        int max = node.getMaxConcurrent() == null || node.getMaxConcurrent() <= 0 ? 2 : node.getMaxConcurrent();
        if (running >= max) return null;

        for (ExecutionJob job : executionJobMapper.selectClaimable(CLAIM_SCAN_LIMIT)) {
            if (job.getEngineVersion() == null) continue;
            if (executionJobMapper.markDispatched(job.getId(), node.getId(), LocalDateTime.now()) != 1) continue;
            executionRecordMapper.setNodeIdByJobId(job.getId(), node.getId(), LocalDateTime.now());
            log.info("[JobQueue] 作业已派发: jobId={}, nodeId={}", job.getId(), node.getId());
            return buildPayload(job);
        }
        return null;
    }

    /**
     * 长轮询：先登记再尝试一次领取，避免登记与入队之间漏掉唤醒。
     * 节点来领取作业说明它在线：刷新最近心跳时间，避免对账把刚领到作业的节点误判为失联
     * （平台重启期间 agent 的心跳线程可能在退避，长轮询却已经恢复）。
     */
    public PollWaiter register(ExecutionNode node, DeferredResult<ResponseEntity<?>> result) {
        ExecutionNode patch = new ExecutionNode();
        patch.setId(node.getId());
        patch.setLastHeartbeatAt(LocalDateTime.now());
        executionNodeMapper.updateById(patch);
        PollWaiter waiter = new PollWaiter(node, result);
        waiting.add(waiter);
        waiter.tryClaim(this);
        return waiter;
    }

    /** 作业封口 / 新作业入队 / 新镜像发布后调用：让所有挂起的长轮询再领取一次 */
    public void wakeAll() {
        for (PollWaiter waiter : new ArrayList<>(waiting)) {
            waiter.tryClaim(this);
        }
    }

    /** 长轮询结束时移出等待集合 */
    public void forget(PollWaiter waiter) {
        if (waiter != null) {
            waiting.remove(waiter);
        }
    }

    NodeJobPayload buildPayload(ExecutionJob job) {
        List<Map<String, Object>> items = new ArrayList<>();
        Map<String, Object> model = null;
        String executionConcurrency = null;
        // 环境域名解析映射：作业项按 seq 升序，同名域名以先入队用例为准（后入队不同 IP 忽略并告警）
        Map<String, String> mergedHosts = new LinkedHashMap<>();
        for (ExecutionJobItem item : executionJobItemMapper.selectByJobId(job.getId())) {
            Map<String, Object> json = readJson(item.getRequestJson());
            items.add(json);
            if (model == null && json.get("executionModel") instanceof Map) model = castMap(json.get("executionModel"));
            if (json.get("executionConcurrency") instanceof String) {
                executionConcurrency = ((String) json.get("executionConcurrency")).trim().toUpperCase();
            }
            mergeHostMapping(job.getId(), json.get("hostMapping"), mergedHosts);
        }
        List<String> extraHosts = new ArrayList<>();
        for (Map.Entry<String, String> entry : mergedHosts.entrySet()) {
            extraHosts.add(entry.getKey() + ":" + entry.getValue());
        }
        Map<String, Object> jobFile = new LinkedHashMap<>();
        jobFile.put("jobId", job.getId());
        jobFile.put("items", items);
        if ("PARALLEL".equals(executionConcurrency)) {
            jobFile.put("executionConcurrency", "PARALLEL");
        }
        if (job.getBatchId() != null && !job.getBatchId().isBlank()) {
            jobFile.put("merge", Map.of("reportId", mergedReportId(job.getBatchId())));
        }
        return new NodeJobPayload(job.getId(), job.getEngineVersion(), job.getMaxRuntimeSec(), buildEnv(model), jobFile,
                extraHosts.isEmpty() ? null : extraHosts);
    }

    /** 合并作业项携带的环境域名解析快照（域名 → IPv4）；先入队者优先，冲突时记录告警 */
    private void mergeHostMapping(String jobId, Object raw, Map<String, String> merged) {
        if (!(raw instanceof Map)) return;
        for (Map.Entry<?, ?> entry : ((Map<?, ?>) raw).entrySet()) {
            if (entry.getKey() == null || !(entry.getValue() instanceof String)) continue;
            String domain = entry.getKey().toString().trim().toLowerCase();
            String ip = ((String) entry.getValue()).trim();
            if (domain.isEmpty() || ip.isEmpty()) continue;
            String existing = merged.get(domain);
            if (existing == null) {
                merged.put(domain, ip);
            } else if (!existing.equals(ip)) {
                log.warn("[JobQueue] 作业 {} 域名解析冲突：{} 已映射到 {}（先入队用例），忽略后入队用例的 {}",
                        jobId, domain, existing, ip);
            }
        }
    }

    /**
     * 作业容器的环境变量：平台地址必须是容器内可达的地址，由部署配置给出。
     * 容器里没有引擎自己的 .env，而 Midscene 在进程启动时就读取模型配置，所以执行模型必须随容器环境变量下发
     * （作业内各用例共用同一份平台模型配置）。
     */
    Map<String, String> buildEnv(Map<String, Object> executionModel) {
        String base = platformBaseUrl == null ? "" : platformBaseUrl.trim().replaceAll("/+$", "");
        Map<String, String> env = new LinkedHashMap<>();
        env.put("PLATFORM_BASE_URL", base);
        env.put("PLATFORM_REPORT_UPLOAD_URL", base + "/api/platform/internal/reports");
        env.put("PLATFORM_REPORT_PUBLIC_BASE_URL", base + "/api/platform/reports/content");
        env.put("PLATFORM_CALLBACK_URL", base + "/api/platform/callback/execution-result");
        env.put("PLATFORM_STARTED_CALLBACK_URL", base + "/api/platform/callback/execution-started");
        env.put("REPORT_UPLOAD_TOKEN", uploadToken);
        // 容器内以非 root 运行且无 SYS_ADMIN，必须关闭 Chromium 沙箱
        env.put("CHROMIUM_SANDBOX", "false");
        env.put("BROWSER_HEADLESS", "true");
        env.put("TZ", "Asia/Shanghai");
        if (executionModel != null) {
            boolean hasVision = isNonBlankText(executionModel.get("visionBaseUrl"))
                    && isNonBlankText(executionModel.get("visionModelName"));
            boolean hasPlanning = isNonBlankText(executionModel.get("baseUrl"))
                    && isNonBlankText(executionModel.get("modelName"));
            // 默认槽位（Midscene Locate 视觉定位）：视觉模型优先，未配置视觉模型时使用基础四项
            if (hasVision) {
                putModelEnv(env, "MIDSCENE_MODEL_", executionModel,
                        "visionBaseUrl", "visionApiKey", "visionModelName", "visionModelFamily");
            } else {
                putModelEnv(env, "MIDSCENE_MODEL_", executionModel, "baseUrl", "apiKey", "modelName", "modelFamily");
            }
            // 规划槽位：执行规划模型（基础四项）；未配置时 Midscene 规划回退默认槽位（视觉模型）
            if (hasPlanning) {
                putModelEnv(env, "MIDSCENE_PLANNING_MODEL_", executionModel, "baseUrl", "apiKey", "modelName", "modelFamily");
            }
            // 视觉识别槽位（aiQuery/aiAssert 等）：视觉模型
            if (hasVision) {
                putModelEnv(env, "MIDSCENE_INSIGHT_MODEL_", executionModel,
                        "visionBaseUrl", "visionApiKey", "visionModelName", "visionModelFamily");
            }
        }
        return env;
    }

    /** 把模型中四个字段按 suffix 映射为环境变量（缺省/空白项不下发） */
    private static void putModelEnv(Map<String, String> env, String prefix, Map<String, Object> model,
                                    String baseUrlKey, String apiKeyKey, String modelNameKey, String modelFamilyKey) {
        putIfPresent(env, prefix + "BASE_URL", model.get(baseUrlKey));
        putIfPresent(env, prefix + "API_KEY", model.get(apiKeyKey));
        putIfPresent(env, prefix + "NAME", model.get(modelNameKey));
        putIfPresent(env, prefix + "FAMILY", model.get(modelFamilyKey));
    }

    private static boolean isNonBlankText(Object value) {
        return value instanceof String && !((String) value).isBlank();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> castMap(Object value) {
        return (Map<String, Object>) value;
    }

    private static void putIfPresent(Map<String, String> env, String key, Object value) {
        if (value instanceof String && !((String) value).isBlank()) env.put(key, (String) value);
    }

    private Map<String, Object> readJson(String json) {
        try {
            return objectMapper.readValue(json, new TypeReference<LinkedHashMap<String, Object>>() {});
        } catch (Exception e) {
            throw new IllegalStateException("执行请求反序列化失败", e);
        }
    }

    /** 平台生成的 ID：32 位十六进制（同时用于目录名与容器名，不含路径字符） */
    public static String newId() {
        return java.util.UUID.randomUUID().toString().replace("-", "");
    }
}
