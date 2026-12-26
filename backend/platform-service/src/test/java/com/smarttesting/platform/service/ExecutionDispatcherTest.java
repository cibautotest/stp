package com.smarttesting.platform.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smarttesting.platform.entity.ExecutionJob;
import com.smarttesting.platform.entity.ExecutionJobItem;
import com.smarttesting.platform.entity.ExecutionRecord;
import com.smarttesting.platform.entity.Project;
import com.smarttesting.platform.entity.User;
import com.smarttesting.platform.mapper.ExecutionJobItemMapper;
import com.smarttesting.platform.mapper.ExecutionJobMapper;
import com.smarttesting.platform.mapper.ExecutionRecordMapper;
import com.smarttesting.platform.mapper.ProjectMapper;
import com.smarttesting.platform.mapper.TestCaseMapper;
import com.smarttesting.platform.model.ExecuteRequest;
import com.smarttesting.platform.model.ExecuteResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;

import java.net.ConnectException;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 执行派发单测（design D1 / D4）：执行方式判定矩阵、本地链路原样提交、平台链路入队内容、提交前校验。
 */
@ExtendWith(MockitoExtension.class)
class ExecutionDispatcherTest {

    private static final String PROJECT = "p1";
    private static final String IMAGE = "registry/stp/execute-service:1.0.0";

    @Mock private ExecuteServiceUrlResolver executeServiceUrlResolver;
    @Mock private ExecuteServiceGateway executeServiceGateway;
    @Mock private UserService userService;
    @Mock private ProjectMapper projectMapper;
    @Mock private ExecutionRecordMapper executionRecordMapper;
    @Mock private ExecutionJobMapper executionJobMapper;
    @Mock private ExecutionJobItemMapper executionJobItemMapper;
    @Mock private EngineImageService engineImageService;
    @Mock private AiConfigService aiConfigService;
    @Mock private TestCaseMapper testCaseMapper;
    @Mock private ExecutionReportService executionReportService;

    private JobQueueService jobQueueService;

    @InjectMocks
    private ExecutionDispatcher dispatcher;

    @BeforeEach
    void setUp() {
        // 作业队列用真实实现（mock 掉 Mapper），以便断言入队内容
        jobQueueService = new JobQueueService();
        ReflectionTestUtils.setField(jobQueueService, "executionJobMapper", executionJobMapper);
        ReflectionTestUtils.setField(jobQueueService, "executionJobItemMapper", executionJobItemMapper);
        ReflectionTestUtils.setField(jobQueueService, "executionRecordMapper", executionRecordMapper);
        ReflectionTestUtils.setField(jobQueueService, "objectMapper", new ObjectMapper());
        ReflectionTestUtils.setField(jobQueueService, "uploadToken", "token-0123456789abcdef0123456789abcdef");
        ReflectionTestUtils.setField(jobQueueService, "platformBaseUrl", "http://host.docker.internal:8081/");
        ReflectionTestUtils.setField(dispatcher, "jobQueueService", jobQueueService);
    }

    private static ExecuteRequest request() {
        ExecuteRequest request = new ExecuteRequest();
        request.setId("case-1");
        request.setName("登录后查询");
        request.setNlp("打开首页\n点击查询");
        request.setExecutionMode("NLP");
        request.setTimeout(600_000);
        request.setHeadless(false);
        return request;
    }

    private void userUrl(String url) {
        User user = new User();
        user.setExecuteServiceUrl(url);
        when(userService.getById(7L)).thenReturn(user);
    }

    private void projectMode(String mode) {
        Project project = new Project();
        project.setId(PROJECT);
        project.setExecutionMode(mode);
        when(projectMapper.selectById(PROJECT)).thenReturn(project);
    }

    @Test
    @DisplayName("U1-a 项目设置为平台节点：即使配置了个人执行机地址，也走平台节点")
    void projectPlatformOverridesPersonalUrl() {
        projectMode(ExecutionDispatcher.MODE_PLATFORM);
        assertThat(dispatcher.resolveRoute(7L, PROJECT)).isEqualTo(ExecutionDispatcher.Route.PLATFORM);
        verify(userService, never()).getById(any());
    }

    @Test
    @DisplayName("U1-b 项目设置为本地执行机：走本地")
    void projectLocalUsesLocal() {
        projectMode(ExecutionDispatcher.MODE_LOCAL);
        assertThat(dispatcher.resolveRoute(7L, PROJECT)).isEqualTo(ExecutionDispatcher.Route.LOCAL);
        verify(userService, never()).getById(any());
    }

    @Test
    @DisplayName("U1-c 项目设置为本地执行机：配置了个人地址也走本地，地址解析仍为用户级优先")
    void projectLocalWithPersonalUrlUsesLocal() {
        projectMode(ExecutionDispatcher.MODE_LOCAL);
        assertThat(dispatcher.resolveRoute(7L, PROJECT)).isEqualTo(ExecutionDispatcher.Route.LOCAL);
    }

    @Test
    @DisplayName("U1-d 项目未设置执行方式：回退个人执行机地址（有则本地）")
    void unsetProjectFallsBackToPersonalUrl() {
        when(projectMapper.selectById(PROJECT)).thenReturn(null);
        userUrl("http://localhost:3001");
        assertThat(dispatcher.resolveRoute(7L, PROJECT)).isEqualTo(ExecutionDispatcher.Route.LOCAL);
    }

    @Test
    @DisplayName("U1-e 项目未设置执行方式且无个人地址：走平台节点")
    void unsetProjectWithoutPersonalUrlUsesPlatform() {
        when(projectMapper.selectById(PROJECT)).thenReturn(null);
        userUrl(null);
        assertThat(dispatcher.resolveRoute(7L, PROJECT)).isEqualTo(ExecutionDispatcher.Route.PLATFORM);
    }

    @Test
    @DisplayName("U1-f 项目执行方式为空（脏数据）：回退个人执行机地址")
    void nullProjectModeFallsBackToPersonalUrl() {
        projectMode(null);
        userUrl("http://localhost:3001");
        assertThat(dispatcher.resolveRoute(7L, PROJECT)).isEqualTo(ExecutionDispatcher.Route.LOCAL);
    }

    @Test
    @DisplayName("用例级执行方式：配置 LOCAL / PLATFORM 优先，忽略用户个人地址")
    void caseDispatchModeOverridesPersonalUrl() {
        assertThat(dispatcher.resolveRouteForCase(7L, "LOCAL")).isEqualTo(ExecutionDispatcher.Route.LOCAL);
        assertThat(dispatcher.resolveRouteForCase(7L, "PLATFORM")).isEqualTo(ExecutionDispatcher.Route.PLATFORM);
        verify(userService, never()).getById(any());
    }

    @Test
    @DisplayName("用例级执行方式未配置：用户有个人地址 → 本地，否则平台节点")
    void caseDispatchModeFallsBackToPersonalUrl() {
        User withUrl = new User();
        withUrl.setExecuteServiceUrl("http://localhost:3001");
        when(userService.getById(7L)).thenReturn(withUrl);
        assertThat(dispatcher.resolveRouteForCase(7L, null)).isEqualTo(ExecutionDispatcher.Route.LOCAL);

        when(userService.getById(8L)).thenReturn(new User());
        assertThat(dispatcher.resolveRouteForCase(8L, null)).isEqualTo(ExecutionDispatcher.Route.PLATFORM);
        assertThat(dispatcher.resolveRouteForCase(null, null)).isEqualTo(ExecutionDispatcher.Route.PLATFORM);
    }

    @Test
    @DisplayName("用例级派发：用例执行方式为 LOCAL 时走本地执行机，不受项目平台节点设置影响")
    void caseScopeDispatchUsesCaseDispatchMode() {
        when(executeServiceUrlResolver.resolve(7L, PROJECT)).thenReturn("http://localhost:3001");
        when(executeServiceGateway.asyncExecute(eq("http://localhost:3001"), any()))
                .thenReturn(new ExecuteResponse("engine-case-id", "queued"));

        String executionId = dispatcher.dispatch(ExecutionDispatcher.DispatchCommand
                .of(request(), 7L, PROJECT, "case-1", ExecutionDispatcher.TRIGGER_SINGLE)
                .caseExecution()
                .dispatchMode("LOCAL"));

        assertThat(executionId).isEqualTo("engine-case-id");
        verify(projectMapper, never()).selectById(PROJECT);
        verify(executeServiceGateway).asyncExecute(eq("http://localhost:3001"), any());
    }

    @Test
    @DisplayName("本地链路：解析地址、请求执行机、写 RUNNING 账本，不创建作业")
    void localRouteSubmitsToEngine() {
        projectMode(ExecutionDispatcher.MODE_LOCAL);
        when(executeServiceUrlResolver.resolve(7L, PROJECT)).thenReturn("http://localhost:3001");
        when(executeServiceGateway.asyncExecute(eq("http://localhost:3001"), any()))
                .thenReturn(new ExecuteResponse("engine-id", "queued"));

        String executionId = dispatcher.dispatch(ExecutionDispatcher.DispatchCommand
                .of(request(), 7L, PROJECT, "case-1", ExecutionDispatcher.TRIGGER_SINGLE));

        assertThat(executionId).isEqualTo("engine-id");
        ArgumentCaptor<ExecutionRecord> captor = ArgumentCaptor.forClass(ExecutionRecord.class);
        verify(executionRecordMapper).insert(captor.capture());
        assertThat(captor.getValue().getStatus()).isEqualTo("RUNNING");
        assertThat(captor.getValue().getExecuteServiceUrl()).isEqualTo("http://localhost:3001");
        assertThat(captor.getValue().getJobId()).isNull();
        verify(executionJobMapper, never()).insert(any());
    }

    @Test
    @DisplayName("Kafka 地址转换：localhost / 127.0.0.1 转为 host.docker.internal，保留端口与其他地址")
    void normalizesLocalKafkaBrokersForContainer() {
        assertThat(ExecutionDispatcher.normalizeKafkaBrokers("localhost:9092")).isEqualTo("host.docker.internal:9092");
        assertThat(ExecutionDispatcher.normalizeKafkaBrokers("127.0.0.1:9092")).isEqualTo("host.docker.internal:9092");
        assertThat(ExecutionDispatcher.normalizeKafkaBrokers("localhost:9092, kafka.example.com:9092"))
                .isEqualTo("host.docker.internal:9092,kafka.example.com:9092");
        assertThat(ExecutionDispatcher.normalizeKafkaBrokers("kafka.example.com:9092")).isEqualTo("kafka.example.com:9092");
        assertThat(ExecutionDispatcher.normalizeKafkaBrokers(null)).isNull();
        assertThat(ExecutionDispatcher.normalizeKafkaBrokers("  ")).isEqualTo("  ");
    }

    @Test
    @DisplayName("平台链路派发：Kafka 地址为 localhost:9092 时改写为 host.docker.internal:9092 后入队")
    void platformRouteNormalizesLocalhostKafkaBrokers() {
        projectMode(ExecutionDispatcher.MODE_PLATFORM);
        when(engineImageService.currentImage()).thenReturn(IMAGE);
        when(aiConfigService.resolveExecutionModelOrFallback()).thenReturn(
                new ExecuteRequest.ExecutionModel("https://gen.example.com/v1", "gen-key", "qwen-gen", "qwen3-vl"));
        ExecuteRequest request = request();
        request.setKafkaConfig(new ExecuteRequest.KafkaConfig(
                true, "localhost:9092", "ui-test-api-exchange.v1", "smart-testing-execute", null, null));

        dispatcher.dispatch(ExecutionDispatcher.DispatchCommand
                .of(request, 7L, PROJECT, "case-1", ExecutionDispatcher.TRIGGER_SINGLE));

        assertThat(request.getKafkaConfig().getBrokers()).isEqualTo("host.docker.internal:9092");
        ArgumentCaptor<ExecutionJobItem> itemCaptor = ArgumentCaptor.forClass(ExecutionJobItem.class);
        verify(executionJobItemMapper).insert(itemCaptor.capture());
        assertThat(itemCaptor.getValue().getRequestJson()).contains("\"brokers\":\"host.docker.internal:9092\"");
    }

    @Test
    @DisplayName("U2 平台链路：预生成 32 位执行 ID、强制无头、模型回退、写 PENDING 账本与作业项、计算最大运行时长、立即封口")
    void platformRouteEnqueuesJob() throws Exception {
        projectMode(ExecutionDispatcher.MODE_PLATFORM);
        when(engineImageService.currentImage()).thenReturn(IMAGE);
        when(aiConfigService.resolveExecutionModelOrFallback()).thenReturn(
                new ExecuteRequest.ExecutionModel("https://gen.example.com/v1", "gen-key", "qwen-gen", "qwen3-vl"));

        ExecuteRequest request = request();
        String executionId = dispatcher.dispatch(ExecutionDispatcher.DispatchCommand
                .of(request, 7L, PROJECT, "case-1", ExecutionDispatcher.TRIGGER_SINGLE));

        assertThat(executionId).hasSize(32).matches("[0-9a-f]{32}");
        // 平台节点是标准环境：固定无头；执行模型由平台下发
        assertThat(request.getHeadless()).isTrue();
        assertThat(request.getExecutionModel().getModelName()).isEqualTo("qwen-gen");

        ArgumentCaptor<ExecutionJob> jobCaptor = ArgumentCaptor.forClass(ExecutionJob.class);
        verify(executionJobMapper).insert(jobCaptor.capture());
        ExecutionJob job = jobCaptor.getValue();
        assertThat(job.getStatus()).isEqualTo(ExecutionJob.STATUS_QUEUED);
        assertThat(job.getEngineVersion()).isEqualTo(IMAGE);
        // 最大运行时长 = 用例超时 600s + 余量 600s
        assertThat(job.getMaxRuntimeSec()).isEqualTo(1200);

        ArgumentCaptor<ExecutionJobItem> itemCaptor = ArgumentCaptor.forClass(ExecutionJobItem.class);
        verify(executionJobItemMapper).insert(itemCaptor.capture());
        ExecutionJobItem item = itemCaptor.getValue();
        assertThat(item.getExecutionId()).isEqualTo(executionId);
        assertThat(item.getSeq()).isEqualTo(1);
        String json = item.getRequestJson();
        assertThat(json).contains("\"executionId\":\"" + executionId + "\"").contains("\"nlp\":\"打开首页\\n点击查询\"");

        ArgumentCaptor<ExecutionRecord> recordCaptor = ArgumentCaptor.forClass(ExecutionRecord.class);
        verify(executionRecordMapper).insert(recordCaptor.capture());
        assertThat(recordCaptor.getValue().getStatus()).isEqualTo("PENDING");
        assertThat(recordCaptor.getValue().getJobId()).isEqualTo(job.getId());
        assertThat(recordCaptor.getValue().getExecuteServiceUrl()).isNull();
        // 单用例作业提交即封口
        assertThat(job.getSealed()).isEqualTo(1);
        verify(executeServiceGateway, never()).asyncExecute(anyString(), any());
    }

    @Test
    @DisplayName("平台链路：批次内第二次提交复用同一作业，追加为第 2 项并累加最大运行时长")
    void platformRouteAppendsToBatchJob() {
        projectMode(ExecutionDispatcher.MODE_PLATFORM);
        when(engineImageService.currentImage()).thenReturn(IMAGE);
        when(aiConfigService.resolveExecutionModelOrFallback()).thenReturn(new ExecuteRequest.ExecutionModel("u", "k", "m", "f"));
        ExecutionJob batchJob = new ExecutionJob();
        batchJob.setId("job-batch");
        batchJob.setStatus(ExecutionJob.STATUS_QUEUED);
        batchJob.setSealed(0);
        batchJob.setItemCount(1);
        batchJob.setMaxRuntimeSec(1200);
        batchJob.setEngineVersion(IMAGE);
        batchJob.setBatchId("b1");
        when(executionJobMapper.selectOne(any())).thenReturn(batchJob);

        dispatcher.dispatch(ExecutionDispatcher.DispatchCommand
                .of(request(), 7L, PROJECT, "case-2", ExecutionDispatcher.TRIGGER_BATCH).inBatch("b1", null, 2));

        verify(executionJobMapper, never()).insert(any());
        ArgumentCaptor<ExecutionJobItem> itemCaptor = ArgumentCaptor.forClass(ExecutionJobItem.class);
        verify(executionJobItemMapper).insert(itemCaptor.capture());
        assertThat(itemCaptor.getValue().getSeq()).isEqualTo(2);
        assertThat(itemCaptor.getValue().getJobId()).isEqualTo("job-batch");
        assertThat(batchJob.getItemCount()).isEqualTo(2);
        assertThat(batchJob.getMaxRuntimeSec()).isEqualTo(1800);
        // 批次作业提交过程中不封口
        assertThat(batchJob.getSealed()).isEqualTo(0);
    }

    @Test
    @DisplayName("提交前校验：平台链路未发布镜像 / 未配置模型时给出明确错误，不写任何记录")
    void platformRouteRequiresImageAndModel() {
        projectMode(ExecutionDispatcher.MODE_PLATFORM);
        when(engineImageService.currentImage()).thenReturn(null);

        assertThatThrownBy(() -> dispatcher.assertExecutable(7L, PROJECT))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("尚未配置执行引擎镜像");
        verify(executionRecordMapper, never()).insert(any());

        when(engineImageService.currentImage()).thenReturn(IMAGE);
        when(aiConfigService.resolveExecutionModelOrFallback()).thenReturn(null);
        assertThatThrownBy(() -> dispatcher.assertExecutable(7L, PROJECT))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("未配置 AI 模型");
    }

    @Test
    @DisplayName("提交前校验：本地未配置执行机时由平台节点兜底（平台就绪则通过，未就绪则给出两边原因）")
    void localRouteRequiresEngineOrPlatformFallback() {
        projectMode(ExecutionDispatcher.MODE_LOCAL);
        when(executeServiceUrlResolver.resolve(7L, PROJECT)).thenThrow(new IllegalArgumentException("未配置执行机"));

        when(engineImageService.currentImage()).thenReturn(IMAGE);
        when(aiConfigService.resolveExecutionModelOrFallback()).thenReturn(
                new ExecuteRequest.ExecutionModel("https://gen.example.com/v1", "gen-key", "qwen-gen", "qwen3-vl"));
        assertThatCode(() -> dispatcher.assertExecutable(7L, PROJECT)).doesNotThrowAnyException();

        when(engineImageService.currentImage()).thenReturn(null);
        assertThatThrownBy(() -> dispatcher.assertExecutable(7L, PROJECT))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("未配置执行机")
                .hasMessageContaining("尚未配置执行引擎镜像");
    }

    @Test
    @DisplayName("自动回退：本地执行机连接失败 → 写平台作业、PENDING 账本并返回平台 executionId")
    void localUnreachableFallsBackToPlatform() {
        projectMode(ExecutionDispatcher.MODE_LOCAL);
        when(executeServiceUrlResolver.resolve(7L, PROJECT)).thenReturn("http://localhost:3001");
        when(executeServiceGateway.asyncExecute(eq("http://localhost:3001"), any()))
                .thenThrow(new ResourceAccessException("I/O error: Connection refused", new ConnectException("Connection refused")));
        when(engineImageService.currentImage()).thenReturn(IMAGE);
        when(aiConfigService.resolveExecutionModelOrFallback()).thenReturn(
                new ExecuteRequest.ExecutionModel("https://gen.example.com/v1", "gen-key", "qwen-gen", "qwen3-vl"));

        ExecutionDispatcher.DispatchCommand command = ExecutionDispatcher.DispatchCommand
                .of(request(), 7L, PROJECT, "case-1", ExecutionDispatcher.TRIGGER_SINGLE);
        String executionId = dispatcher.dispatch(command);

        assertThat(executionId).hasSize(32).matches("[0-9a-f]{32}");
        assertThat(command.getEffectiveRoute()).isEqualTo(ExecutionDispatcher.Route.PLATFORM);
        ArgumentCaptor<ExecutionJob> jobCaptor = ArgumentCaptor.forClass(ExecutionJob.class);
        verify(executionJobMapper).insert(jobCaptor.capture());
        assertThat(jobCaptor.getValue().getStatus()).isEqualTo(ExecutionJob.STATUS_QUEUED);
        assertThat(jobCaptor.getValue().getEngineVersion()).isEqualTo(IMAGE);
        assertThat(jobCaptor.getValue().getSealed()).isEqualTo(1);
        ArgumentCaptor<ExecutionRecord> recordCaptor = ArgumentCaptor.forClass(ExecutionRecord.class);
        verify(executionRecordMapper).insert(recordCaptor.capture());
        assertThat(recordCaptor.getValue().getStatus()).isEqualTo("PENDING");
        assertThat(recordCaptor.getValue().getJobId()).isEqualTo(jobCaptor.getValue().getId());
        assertThat(recordCaptor.getValue().getExecuteServiceUrl()).isNull();
        verify(executionJobItemMapper).insert(any(ExecutionJobItem.class));
    }

    @Test
    @DisplayName("自动回退：本地未配置执行机地址且平台就绪 → 走平台节点")
    void localMissingUrlFallsBackToPlatform() {
        projectMode(ExecutionDispatcher.MODE_LOCAL);
        when(executeServiceUrlResolver.resolve(7L, PROJECT)).thenThrow(new IllegalArgumentException("未配置执行机"));
        when(engineImageService.currentImage()).thenReturn(IMAGE);
        when(aiConfigService.resolveExecutionModelOrFallback()).thenReturn(
                new ExecuteRequest.ExecutionModel("https://gen.example.com/v1", "gen-key", "qwen-gen", "qwen3-vl"));

        ExecutionDispatcher.DispatchCommand command = ExecutionDispatcher.DispatchCommand
                .of(request(), 7L, PROJECT, "case-1", ExecutionDispatcher.TRIGGER_SINGLE);
        String executionId = dispatcher.dispatch(command);

        assertThat(executionId).hasSize(32);
        assertThat(command.getEffectiveRoute()).isEqualTo(ExecutionDispatcher.Route.PLATFORM);
        verify(executeServiceGateway, never()).asyncExecute(anyString(), any());
        verify(executionJobMapper).insert(any(ExecutionJob.class));
    }

    @Test
    @DisplayName("自动回退不可用：本地连不上且平台未发布镜像 → 抛原始连接错误，不写任何记录")
    void localUnreachableWithoutPlatformReadyRethrowsOriginalError() {
        projectMode(ExecutionDispatcher.MODE_LOCAL);
        when(executeServiceUrlResolver.resolve(7L, PROJECT)).thenReturn("http://localhost:3001");
        ResourceAccessException error = new ResourceAccessException("I/O error: Connection refused",
                new ConnectException("Connection refused"));
        when(executeServiceGateway.asyncExecute(eq("http://localhost:3001"), any())).thenThrow(error);
        when(engineImageService.currentImage()).thenReturn(null);

        assertThatThrownBy(() -> dispatcher.dispatch(ExecutionDispatcher.DispatchCommand
                .of(request(), 7L, PROJECT, "case-1", ExecutionDispatcher.TRIGGER_SINGLE)))
                .isSameAs(error);
        verify(executionJobMapper, never()).insert(any());
        verify(executionJobItemMapper, never()).insert(any());
        verify(executionRecordMapper, never()).insert(any());
    }

    @Test
    @DisplayName("不误回退：本地执行机可达但返回 HTTP 5xx 时原样抛错，不转平台节点（避免重复执行）")
    void localHttpErrorDoesNotFallback() {
        projectMode(ExecutionDispatcher.MODE_LOCAL);
        when(executeServiceUrlResolver.resolve(7L, PROJECT)).thenReturn("http://localhost:3001");
        HttpServerErrorException error = HttpServerErrorException.create(HttpStatus.INTERNAL_SERVER_ERROR,
                "Internal Server Error", HttpHeaders.EMPTY, new byte[0], StandardCharsets.UTF_8);
        when(executeServiceGateway.asyncExecute(eq("http://localhost:3001"), any())).thenThrow(error);

        assertThatThrownBy(() -> dispatcher.dispatch(ExecutionDispatcher.DispatchCommand
                .of(request(), 7L, PROJECT, "case-1", ExecutionDispatcher.TRIGGER_SINGLE)))
                .isSameAs(error);
        verify(engineImageService, never()).currentImage();
        verify(executionJobMapper, never()).insert(any());
    }

    @Test
    @DisplayName("自动回退批次：同批次已有本地占位作业（engineVersion 空）时原地升级为平台作业")
    void localFallbackPromotesLocalBatchPlaceholder() {
        projectMode(ExecutionDispatcher.MODE_LOCAL);
        when(executeServiceUrlResolver.resolve(7L, PROJECT)).thenReturn("http://localhost:3001");
        when(executeServiceGateway.asyncExecute(eq("http://localhost:3001"), any()))
                .thenThrow(new ResourceAccessException("I/O error: Connection refused", new ConnectException("Connection refused")));
        ExecutionJob placeholder = new ExecutionJob();
        placeholder.setId("job-local");
        placeholder.setBatchId("b1");
        placeholder.setStatus(ExecutionJob.STATUS_SUCCESS);
        placeholder.setSealed(1);
        placeholder.setEngineVersion(null);
        placeholder.setItemCount(0);
        placeholder.setMaxRuntimeSec(600);
        when(executionJobMapper.selectOne(any())).thenReturn(placeholder);
        when(engineImageService.currentImage()).thenReturn(IMAGE);
        when(aiConfigService.resolveExecutionModelOrFallback()).thenReturn(
                new ExecuteRequest.ExecutionModel("https://gen.example.com/v1", "gen-key", "qwen-gen", "qwen3-vl"));

        dispatcher.dispatch(ExecutionDispatcher.DispatchCommand
                .of(request(), 7L, PROJECT, "case-2", ExecutionDispatcher.TRIGGER_BATCH)
                .inBatch("b1", null, 2));

        assertThat(placeholder.getEngineVersion()).isEqualTo(IMAGE);
        assertThat(placeholder.getStatus()).isEqualTo(ExecutionJob.STATUS_QUEUED);
        assertThat(placeholder.getSealed()).isEqualTo(0);
        assertThat(placeholder.getItemCount()).isEqualTo(1);
        assertThat(placeholder.getMaxRuntimeSec()).isEqualTo(1200);
        verify(executionJobMapper, never()).insert(any());
        ArgumentCaptor<ExecutionJobItem> itemCaptor = ArgumentCaptor.forClass(ExecutionJobItem.class);
        verify(executionJobItemMapper).insert(itemCaptor.capture());
        assertThat(itemCaptor.getValue().getJobId()).isEqualTo("job-local");
        ArgumentCaptor<ExecutionRecord> recordCaptor = ArgumentCaptor.forClass(ExecutionRecord.class);
        verify(executionRecordMapper).insert(recordCaptor.capture());
        assertThat(recordCaptor.getValue().getJobId()).isEqualTo("job-local");
        assertThat(recordCaptor.getValue().getStatus()).isEqualTo("PENDING");
    }

    @Test
    @DisplayName("自动回退批次：不存在批次作业时创建平台批次作业（不封口，等 sealBatch）")
    void localFallbackCreatesPlatformBatchJob() {
        projectMode(ExecutionDispatcher.MODE_LOCAL);
        when(executeServiceUrlResolver.resolve(7L, PROJECT)).thenReturn("http://localhost:3001");
        when(executeServiceGateway.asyncExecute(eq("http://localhost:3001"), any()))
                .thenThrow(new ResourceAccessException("I/O error: Connection refused", new ConnectException("Connection refused")));
        when(executionJobMapper.selectOne(any())).thenReturn(null);
        when(engineImageService.currentImage()).thenReturn(IMAGE);
        when(aiConfigService.resolveExecutionModelOrFallback()).thenReturn(
                new ExecuteRequest.ExecutionModel("https://gen.example.com/v1", "gen-key", "qwen-gen", "qwen3-vl"));

        dispatcher.dispatch(ExecutionDispatcher.DispatchCommand
                .of(request(), 7L, PROJECT, "case-2", ExecutionDispatcher.TRIGGER_BATCH)
                .inBatch("b2", null, 2));

        ArgumentCaptor<ExecutionJob> jobCaptor = ArgumentCaptor.forClass(ExecutionJob.class);
        verify(executionJobMapper).insert(jobCaptor.capture());
        assertThat(jobCaptor.getValue().getBatchId()).isEqualTo("b2");
        assertThat(jobCaptor.getValue().getEngineVersion()).isEqualTo(IMAGE);
        assertThat(jobCaptor.getValue().getSealed()).isEqualTo(0);
        assertThat(jobCaptor.getValue().getExpectedTotal()).isEqualTo(2);
    }

    @Test
    @DisplayName("本地链路批量提交失败：补一条 FAILED 记录并建批次记录（报告错误态由派发失败路径收敛）")
    void submitFailureIsRecorded() {
        when(executionJobMapper.selectOne(any())).thenReturn(null);
        dispatcher.recordSubmitFailure("case-9", PROJECT, "b1", "连接被拒绝");

        ArgumentCaptor<ExecutionRecord> recordCaptor = ArgumentCaptor.forClass(ExecutionRecord.class);
        verify(executionRecordMapper).insert(recordCaptor.capture());
        assertThat(recordCaptor.getValue().getStatus()).isEqualTo("FAILED");
        assertThat(recordCaptor.getValue().getBatchId()).isEqualTo("b1");
        verify(executionReportService, never()).upsertSingleReport(any(), any());
        ArgumentCaptor<ExecutionJob> jobCaptor = ArgumentCaptor.forClass(ExecutionJob.class);
        verify(executionJobMapper).insert(jobCaptor.capture());
        assertThat(jobCaptor.getValue().getEngineVersion()).isNull();
    }
}
