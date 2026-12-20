package com.smarttesting.platform.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smarttesting.platform.entity.ExecutionJob;
import com.smarttesting.platform.entity.ExecutionJobItem;
import com.smarttesting.platform.entity.ExecutionNode;
import com.smarttesting.platform.mapper.ExecutionJobItemMapper;
import com.smarttesting.platform.mapper.ExecutionJobMapper;
import com.smarttesting.platform.mapper.ExecutionRecordMapper;
import com.smarttesting.platform.model.node.NodeJobPayload;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 平台侧作业队列单测（design D4 / D5）：封口后才可领取、容量与镜像版本匹配、领取用条件更新、载荷结构。
 */
@ExtendWith(MockitoExtension.class)
class JobQueueServiceTest {

    private static final String IMAGE = "registry/stp/execute-service:1.0.0";

    @Mock private ExecutionJobMapper executionJobMapper;
    @Mock private ExecutionJobItemMapper executionJobItemMapper;
    @Mock private ExecutionRecordMapper executionRecordMapper;
    @Mock private com.smarttesting.platform.mapper.ExecutionNodeMapper executionNodeMapper;

    @InjectMocks
    private JobQueueService queue;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(queue, "objectMapper", new ObjectMapper());
        ReflectionTestUtils.setField(queue, "uploadToken", "token-0123456789abcdef0123456789abcdef");
        ReflectionTestUtils.setField(queue, "platformBaseUrl", "http://10.0.0.1:8081/");
    }

    private static ExecutionNode node(String status, int maxConcurrent, String images) {
        ExecutionNode node = new ExecutionNode();
        node.setId("n1");
        node.setStatus(status);
        node.setMaxConcurrent(maxConcurrent);
        node.setLocalImages(images);
        return node;
    }

    private static ExecutionJob job(String id, String engineVersion) {
        ExecutionJob job = new ExecutionJob();
        job.setId(id);
        job.setStatus(ExecutionJob.STATUS_QUEUED);
        job.setSealed(1);
        job.setEngineVersion(engineVersion);
        job.setBatchId(null);
        job.setItemCount(1);
        job.setMaxRuntimeSec(1200);
        job.setCreatedAt(java.time.LocalDateTime.now());
        return job;
    }

    @Test
    @DisplayName("U3 单用例作业创建时不封口；批次作业创建后保持未封口，sealBatch 后才封口")
    void batchJobIsSealedOnlyAfterSealBatch() {
        ExecutionJob single = queue.createJob(ExecutionDispatcher.TRIGGER_SINGLE, null, null, null, "p1", 1L, IMAGE);
        assertThat(single.getSealed()).isEqualTo(0);
        queue.seal(single);
        assertThat(single.getSealed()).isEqualTo(1);

        ExecutionJob batch = queue.createJob(ExecutionDispatcher.TRIGGER_BATCH, "b1", null, 3, "p1", 1L, IMAGE);
        assertThat(batch.getSealed()).isEqualTo(0);
        assertThat(batch.getMaxRuntimeSec()).isEqualTo(600);
        when(executionJobMapper.selectOne(any())).thenReturn(batch);
        queue.sealBatch("b1");
        assertThat(batch.getSealed()).isEqualTo(1);
    }

    @Test
    @DisplayName("U4-a 节点已禁用：不派发")
    void disabledNodeGetsNothing() {
        assertThat(queue.claim(node(ExecutionNodeService.STATUS_DISABLED, 2, "[\"" + IMAGE + "\"]"))).isNull();
        verify(executionJobMapper, never()).selectClaimable(anyInt());
    }

    @Test
    @DisplayName("U4-b 节点没有空位（运行中作业数已达并发上限）：不派发")
    void fullNodeGetsNothing() {
        when(executionJobMapper.selectActiveByNode("n1")).thenReturn(List.of(new ExecutionJob(), new ExecutionJob()));
        assertThat(queue.claim(node(ExecutionNodeService.STATUS_ONLINE, 2, "[\"" + IMAGE + "\"]"))).isNull();
        verify(executionJobMapper, never()).selectClaimable(anyInt());
    }

    @Test
    @DisplayName("节点本地没有作业要求的镜像：仍然派发，由节点启动容器时直接报错")
    void nodeWithoutImageStillClaimsJob() {
        when(executionJobMapper.selectActiveByNode("n1")).thenReturn(List.of());
        when(executionJobMapper.selectClaimable(20)).thenReturn(List.of(job("j1", IMAGE)));
        when(executionJobMapper.markDispatched(eq("j1"), eq("n1"), any())).thenReturn(1);
        when(executionJobItemMapper.selectByJobId("j1")).thenReturn(List.of());

        NodeJobPayload payload = queue.claim(node(ExecutionNodeService.STATUS_ONLINE, 2, "[]"));

        assertThat(payload).isNotNull();
        assertThat(payload.getImage()).isEqualTo(IMAGE);
        verify(executionJobMapper).markDispatched(eq("j1"), eq("n1"), any());
    }

    @Test
    @DisplayName("U4-d 有空位且版本匹配：领取最早入队的作业，写节点与账本，返回容器载荷")
    void claimBuildsPayload() throws Exception {
        when(executionJobMapper.selectActiveByNode("n1")).thenReturn(List.of());
        ExecutionJob older = job("j-old", "registry/stp/execute-service:0.9.0");
        ExecutionJob match = job("j-new", IMAGE);
        match.setBatchId("b1");
        when(executionJobMapper.selectClaimable(20)).thenReturn(List.of(older, match));
        when(executionJobMapper.markDispatched(eq("j-old"), eq("n1"), any())).thenReturn(0);
        when(executionJobMapper.markDispatched(eq("j-new"), eq("n1"), any())).thenReturn(1);
        ExecutionJobItem item = new ExecutionJobItem();
        item.setJobId("j-new");
        item.setSeq(1);
        item.setRequestJson("{\"nlp\":\"打开首页\",\"executionId\":\"abc\",\"executionModel\":{\"baseUrl\":\"https://m.example.com/v1\",\"apiKey\":\"sk-1\",\"modelName\":\"qwen3-vl-plus\",\"modelFamily\":\"qwen3-vl\"}}");
        when(executionJobItemMapper.selectByJobId("j-new")).thenReturn(List.of(item));

        NodeJobPayload payload = queue.claim(node(ExecutionNodeService.STATUS_ONLINE, 2, "[\"" + IMAGE + "\"]"));

        assertThat(payload).isNotNull();
        assertThat(payload.getJobId()).isEqualTo("j-new");
        assertThat(payload.getImage()).isEqualTo(IMAGE);
        assertThat(payload.getMaxRuntimeSec()).isEqualTo(1200);
        // 平台地址必须是容器内可达的地址，随作业下发
        assertThat(payload.getEnv()).containsEntry("PLATFORM_CALLBACK_URL", "http://10.0.0.1:8081/api/platform/callback/execution-result")
                .containsEntry("REPORT_UPLOAD_TOKEN", "token-0123456789abcdef0123456789abcdef")
                .containsEntry("CHROMIUM_SANDBOX", "false")
                // 容器里没有引擎的 .env：执行模型必须随容器环境变量下发
                .containsEntry("MIDSCENE_MODEL_NAME", "qwen3-vl-plus")
                .containsEntry("MIDSCENE_MODEL_API_KEY", "sk-1");
        assertThat(payload.getJobFile()).containsEntry("jobId", "j-new");
        assertThat(payload.getJobFile()).containsKey("merge");
        assertThat(((Map<?, ?>) payload.getJobFile().get("merge")).get("reportId")).isEqualTo("batch-b1");
        List<?> items = (List<?>) payload.getJobFile().get("items");
        assertThat(((Map<?, ?>) items.get(0)).get("executionId")).isEqualTo("abc");
        verify(executionRecordMapper).setNodeIdByJobId(eq("j-new"), eq("n1"), any());
    }

    @Test
    @DisplayName("领取用条件更新：作业已被其他节点领走时放弃本次领取")
    void claimGivesUpWhenAlreadyTaken() {
        when(executionJobMapper.selectActiveByNode("n1")).thenReturn(List.of());
        when(executionJobMapper.selectClaimable(20)).thenReturn(List.of(job("j1", IMAGE)));
        when(executionJobMapper.markDispatched(eq("j1"), eq("n1"), any())).thenReturn(0);
        assertThat(queue.claim(node(ExecutionNodeService.STATUS_ONLINE, 2, "[\"" + IMAGE + "\"]"))).isNull();
        verify(executionRecordMapper, never()).setNodeIdByJobId(anyString(), anyString(), any());
    }

    @Test
    @DisplayName("作业项保存完整请求并带上平台预生成的执行 ID")
    void appendItemStoresRequestWithExecutionId() throws Exception {
        ExecutionJob job = new ExecutionJob();
        job.setId("j1");
        job.setItemCount(0);
        job.setMaxRuntimeSec(600);
        job.setEngineVersion(IMAGE);
        com.smarttesting.platform.model.ExecuteRequest request = new com.smarttesting.platform.model.ExecuteRequest();
        request.setId("case-1");
        request.setNlp("步骤");
        request.setTimeout(300_000);

        int seq = queue.appendItem(job, "exec-1", request);

        assertThat(seq).isEqualTo(1);
        assertThat(job.getMaxRuntimeSec()).isEqualTo(900);
        ArgumentCaptor<ExecutionJobItem> captor = ArgumentCaptor.forClass(ExecutionJobItem.class);
        verify(executionJobItemMapper).insert(captor.capture());
        Map<String, Object> json = new ObjectMapper().readValue(captor.getValue().getRequestJson(), new TypeReference<Map<String, Object>>() {});
        assertThat(json).containsEntry("executionId", "exec-1").containsEntry("nlp", "步骤").containsEntry("id", "case-1");
    }

    @Test
    @DisplayName("长轮询：没有作业时保持挂起（不能立即返回，否则 agent 会立刻再次轮询形成风暴）；作业入队并唤醒后返回载荷")
    void pollWaitsUntilJobAvailable() {
        when(executionJobMapper.selectActiveByNode("n1")).thenReturn(List.of());
        when(executionJobMapper.selectClaimable(20)).thenReturn(List.of(), List.of(job("j1", IMAGE)));
        when(executionJobMapper.markDispatched(eq("j1"), eq("n1"), any())).thenReturn(1);
        org.springframework.web.context.request.async.DeferredResult<org.springframework.http.ResponseEntity<?>> result =
                new org.springframework.web.context.request.async.DeferredResult<>(25000L);
        ExecutionNode node = node(ExecutionNodeService.STATUS_ONLINE, 2, "[\"" + IMAGE + "\"]");

        JobQueueService.PollWaiter waiter = queue.register(node, result);

        assertThat(result.hasResult()).isFalse();
        // 节点来领取作业即视为在线：刷新最近心跳时间
        org.mockito.ArgumentCaptor<ExecutionNode> touched = org.mockito.ArgumentCaptor.forClass(ExecutionNode.class);
        verify(executionNodeMapper).updateById(touched.capture());
        assertThat(touched.getValue().getId()).isEqualTo("n1");
        assertThat(touched.getValue().getLastHeartbeatAt()).isNotNull();
        queue.wakeAll();
        assertThat(result.hasResult()).isTrue();
        assertThat(((org.springframework.http.ResponseEntity<?>) result.getResult()).getStatusCodeValue()).isEqualTo(200);
        queue.forget(waiter);
    }
}
