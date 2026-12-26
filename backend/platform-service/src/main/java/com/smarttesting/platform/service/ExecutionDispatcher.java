package com.smarttesting.platform.service;

import com.smarttesting.platform.entity.ExecutionJob;
import com.smarttesting.platform.entity.ExecutionRecord;
import com.smarttesting.platform.entity.Project;
import com.smarttesting.platform.entity.Report;
import com.smarttesting.platform.entity.TestCase;
import com.smarttesting.platform.entity.User;
import com.smarttesting.platform.mapper.ExecutionRecordMapper;
import com.smarttesting.platform.mapper.ProjectMapper;
import com.smarttesting.platform.mapper.TestCaseMapper;
import com.smarttesting.platform.model.CaseExecutionConfig;
import com.smarttesting.platform.model.ExecuteRequest;
import com.smarttesting.platform.model.ExecuteResponse;
import com.smarttesting.platform.util.ReportConstants;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.ResourceAccessException;

import javax.annotation.Resource;
import java.io.IOException;
import java.time.LocalDateTime;

/**
 * 执行派发服务：所有执行入口（单用例、调试、创建并执行、批量、测试计划、定时任务）的唯一分支点。
 * <ul>
 *   <li>本地执行机链路：解析执行机地址 → 请求执行机 → 写账本（原有行为）</li>
 *   <li>平台节点链路：平台预生成执行 ID → 写 PENDING 账本与作业项 → 节点长轮询时领取（平台不请求节点）</li>
 * </ul>
 * 执行方式判定：非用例级入口按项目设置优先（D1）；用例级执行按用例执行配置的
 * dispatchMode 判定，未配置时按"用户有个人执行机地址 → 本地，否则平台节点"默认规则。
 */
@Service
public class ExecutionDispatcher {

    private static final Logger log = LoggerFactory.getLogger(ExecutionDispatcher.class);

    public static final String MODE_LOCAL = "LOCAL";
    public static final String MODE_PLATFORM = "PLATFORM";

    public static final String TRIGGER_SINGLE = "SINGLE";
    public static final String TRIGGER_DEBUG = "DEBUG";
    public static final String TRIGGER_CREATE_AND_EXECUTE = "CREATE_AND_EXECUTE";
    public static final String TRIGGER_BATCH = "BATCH";
    public static final String TRIGGER_PLAN = "PLAN";

    public enum Route { LOCAL, PLATFORM }

    /** 一次执行提交：请求 + 归属信息 + 触发类型；批量 / 计划再带批次信息 */
    public static class DispatchCommand {
        private ExecuteRequest request;
        private Long userId;
        private String projectId;
        private String caseId;
        private String triggerType;
        private String batchId;
        private String planId;
        private Integer expectedTotal;
        private String dispatchedContentHash;
        private CaseExecutionService.ParameterContext parameterContext;
        /** 本地执行机链路是否写账本（调试执行沿用旧行为不写；平台节点链路始终写账本） */
        private boolean writeRecord = true;
        /** 用例级执行方式（LOCAL / PLATFORM）；为空时按用户个人执行机地址判定 */
        private String dispatchMode;
        /** 是否用例级执行（按用例执行配置 / 用户地址默认规则判定，而不是项目执行方式） */
        private boolean caseExecution;
        /** 预创建的报告ID（测试计划内用例报告由计划执行服务提前批量创建） */
        private Long existingReportId;
        /** 报告执行方式: manual/scheduled */
        private String reportTriggerType = ReportConstants.TRIGGER_MANUAL;
        /** 报告执行环境ID快照 */
        private String reportEnvironmentId;
        /** 所属测试计划报告ID */
        private Long planReportId;
        /** 是否自动预创建用例报告（调试执行不创建） */
        private boolean createReport = true;
        /** 本次执行配置快照 JSON（写入报告，报告概览展示） */
        private String executionConfig;
        /** 实际生效的执行链路（本地不可达自动回退平台节点后为 PLATFORM） */
        private Route effectiveRoute;

        public static DispatchCommand of(ExecuteRequest request, Long userId, String projectId, String caseId, String triggerType) {
            DispatchCommand c = new DispatchCommand();
            c.request = request;
            c.userId = userId;
            c.projectId = projectId;
            c.caseId = caseId;
            c.triggerType = triggerType;
            return c;
        }

        /** 归入某个批次（批量 / 计划 / 定时任务）；expectedTotal 为批次期望用例总数（计划结果统计用） */
        public DispatchCommand inBatch(String batchId, String planId, Integer expectedTotal) {
            this.batchId = batchId;
            this.planId = planId;
            this.expectedTotal = expectedTotal;
            return this;
        }

        public DispatchCommand record(String dispatchedContentHash, CaseExecutionService.ParameterContext parameterContext) {
            this.dispatchedContentHash = dispatchedContentHash;
            this.parameterContext = parameterContext;
            return this;
        }

        /** 本地执行机链路不写账本（调试执行） */
        public DispatchCommand withoutRecord() {
            this.writeRecord = false;
            return this;
        }

        /** 用例级执行配置指定的执行方式（LOCAL / PLATFORM）；null = 按用户地址默认规则 */
        public DispatchCommand dispatchMode(String dispatchMode) {
            this.dispatchMode = CaseExecutionConfig.normalizeDispatchMode(dispatchMode);
            return this;
        }

        /** 标记为用例级执行：路由按用例执行配置判定 */
        public DispatchCommand caseExecution() {
            this.caseExecution = true;
            return this;
        }

        /** 使用已预创建的报告（计划内用例），不再重复创建 */
        public DispatchCommand existingReport(Long reportId, Long planReportId) {
            this.existingReportId = reportId;
            this.planReportId = planReportId;
            return this;
        }

        public DispatchCommand reportTriggerType(String triggerType) {
            this.reportTriggerType = triggerType == null ? ReportConstants.TRIGGER_MANUAL : triggerType;
            return this;
        }

        public DispatchCommand reportEnvironmentId(String environmentId) {
            this.reportEnvironmentId = environmentId;
            return this;
        }

        public DispatchCommand planReportId(Long planReportId) {
            this.planReportId = planReportId;
            return this;
        }

        /** 不创建报告（调试执行） */
        public DispatchCommand withoutReport() {
            this.createReport = false;
            return this;
        }

        /** 本次执行配置快照（写入预创建的报告） */
        public DispatchCommand executionConfig(String executionConfig) {
            this.executionConfig = executionConfig;
            return this;
        }

        public ExecuteRequest getRequest() { return request; }
        public String getCaseId() { return caseId; }
        public String getBatchId() { return batchId; }
        public String getTriggerType() { return triggerType; }
        public CaseExecutionService.ParameterContext getParameterContext() { return parameterContext; }
        public String getDispatchMode() { return dispatchMode; }
        public boolean isCaseExecution() { return caseExecution; }
        public Long getExistingReportId() { return existingReportId; }
        public String getReportTriggerType() { return reportTriggerType; }
        public String getReportEnvironmentId() { return reportEnvironmentId; }
        public Long getPlanReportId() { return planReportId; }
        public boolean isCreateReport() { return createReport; }
        public String getExecutionConfig() { return executionConfig; }
        /** 实际生效的链路：本地不可达自动回退后为 PLATFORM */
        public Route getEffectiveRoute() { return effectiveRoute; }
    }

    @Resource
    private ExecuteServiceUrlResolver executeServiceUrlResolver;

    @Resource
    private ExecuteServiceGateway executeServiceGateway;

    @Resource
    private UserService userService;

    @Resource
    private ProjectMapper projectMapper;

    @Resource
    private ExecutionRecordMapper executionRecordMapper;

    @Resource
    private JobQueueService jobQueueService;

    @Resource
    private EngineImageService engineImageService;

    @Resource
    private AiConfigService aiConfigService;

    @Resource
    private TestCaseMapper testCaseMapper;

    @Resource
    private ExecutionReportService executionReportService;

    /**
     * 执行方式判定：项目设置优先（LOCAL → 本地，PLATFORM → 平台节点，忽略个人执行机地址）；
     * 项目未设置执行方式时回退个人执行机地址（有则本地，否则平台节点）。
     * 走本地链路时执行机地址仍按"用户级 > 项目级"解析。
     */
    public Route resolveRoute(Long userId, String projectId) {
        Project project = projectId == null ? null : projectMapper.selectById(projectId);
        if (project != null) {
            if (MODE_LOCAL.equals(project.getExecutionMode())) return Route.LOCAL;
            if (MODE_PLATFORM.equals(project.getExecutionMode())) return Route.PLATFORM;
        }
        if (userId != null) {
            User user = userService.getById(userId);
            if (user != null && hasText(user.getExecuteServiceUrl())) return Route.LOCAL;
        }
        return Route.PLATFORM;
    }

    /**
     * 用例级执行方式判定：用例执行配置里的执行方式优先（LOCAL / PLATFORM）；
     * 未配置时按默认规则：用户配置了个人执行机地址则本地执行，否则平台节点执行。
     */
    public Route resolveRouteForCase(Long userId, String caseDispatchMode) {
        Route explicit = routeOfDispatchMode(caseDispatchMode);
        if (explicit != null) return explicit;
        if (userId != null) {
            User user = userService.getById(userId);
            if (user != null && hasText(user.getExecuteServiceUrl())) return Route.LOCAL;
        }
        return Route.PLATFORM;
    }

    private static Route routeOfDispatchMode(String dispatchMode) {
        String normalized = CaseExecutionConfig.normalizeDispatchMode(dispatchMode);
        if (MODE_LOCAL.equals(normalized)) return Route.LOCAL;
        if (MODE_PLATFORM.equals(normalized)) return Route.PLATFORM;
        return null;
    }

    /**
     * 提交前的可行性校验（批量 / 计划在提交任何用例之前调用，给出明确的配置错误）：
     * 本地链路要求能解析出执行机地址；平台节点链路要求已配置引擎镜像且配置了模型。
     */
    public void assertExecutable(Long userId, String projectId) {
        if (resolveRoute(userId, projectId) == Route.LOCAL) {
            assertLocalOrPlatformReady(userId, projectId);
            return;
        }
        requirePlatformReady();
    }

    /**
     * 带显式执行方式的提交前校验（测试计划执行配置指定 dispatchMode 时使用）：
     * LOCAL 要求能解析出执行机地址；PLATFORM 要求已配置镜像且配置了模型；为空时按项目/用户默认规则。
     */
    public void assertExecutable(Long userId, String projectId, String dispatchMode) {
        Route explicit = routeOfDispatchMode(dispatchMode);
        if (explicit == Route.LOCAL) {
            assertLocalOrPlatformReady(userId, projectId);
            return;
        }
        if (explicit == Route.PLATFORM) {
            requirePlatformReady();
            return;
        }
        assertExecutable(userId, projectId);
    }

    /**
     * 本地链路提交前校验：能解析出本地执行机地址即可；未配置地址时由平台节点兜底，
     * 因此要求平台节点已配置镜像与模型（本地不可达时会在派发阶段自动回退平台节点）。
     */
    private void assertLocalOrPlatformReady(Long userId, String projectId) {
        try {
            executeServiceUrlResolver.resolve(userId, projectId);
        } catch (IllegalArgumentException localMissing) {
            try {
                requirePlatformReady();
            } catch (IllegalArgumentException platformNotReady) {
                throw new IllegalArgumentException(
                        localMissing.getMessage() + "；平台节点不可用：" + platformNotReady.getMessage());
            }
        }
    }

    private void requirePlatformReady() {
        if (engineImageService.currentImage() == null) {
            throw new IllegalArgumentException("平台尚未配置执行引擎镜像，请联系管理员在「执行节点」页配置");
        }
        if (aiConfigService.resolveExecutionModelOrFallback() == null) {
            throw new IllegalArgumentException("未配置 AI 模型，无法在平台节点上执行");
        }
    }

    /** 提交一次执行，返回 executionId */
    public String dispatch(DispatchCommand command) {
        Long reportId = prepareReport(command);
        try {
            Route route = command.isCaseExecution()
                    ? resolveRouteForCase(command.userId, command.getDispatchMode())
                    : resolveRoute(command.userId, command.projectId);
            if (route == Route.PLATFORM) {
                command.effectiveRoute = Route.PLATFORM;
                return dispatchToPlatform(command);
            }
            return dispatchToLocal(command);
        } catch (RuntimeException e) {
            if (reportId != null) {
                executionReportService.completeReport(String.valueOf(reportId), null, ReportConstants.STATUS_ERROR,
                        null, null, "提交执行失败：" + e.getMessage(), null, LocalDateTime.now());
            }
            throw e;
        }
    }

    /** 执行前预创建用例报告（计划内用例报告由计划服务提前批量创建）；返回本次使用的 reportId */
    private Long prepareReport(DispatchCommand command) {
        Long reportId = command.getExistingReportId();
        if (reportId == null && command.isCreateReport()) {
            TestCase testCase = command.caseId == null ? null : testCaseMapper.selectById(command.caseId);
            if (testCase != null) {
                Report report = executionReportService.createCaseReport(testCase, command.userId,
                        command.getReportTriggerType(), command.getReportEnvironmentId(),
                        command.getPlanReportId(), command.batchId, ReportConstants.STATUS_STARTING,
                        command.getExecutionConfig());
                reportId = report.getId();
                // 最近报告关联：单条 / 创建即执行 / 批量（含定时批量）写入；测试计划内报告不写入
                if (command.getPlanReportId() == null && reportId != null) {
                    testCaseMapper.updateLastReportId(testCase.getId(), reportId);
                }
            }
        }
        command.request.setReportId(reportId == null ? null : String.valueOf(reportId));
        return reportId;
    }

    private void bindReportExecutionId(DispatchCommand command, String executionId) {
        String reportId = command.request.getReportId();
        if (reportId == null || reportId.isBlank()) return;
        try {
            executionReportService.bindExecutionId(Long.parseLong(reportId.trim()), executionId);
        } catch (NumberFormatException ignored) {
            // reportId 非数字时忽略
        }
    }

    /** 本地执行机链路：解析地址 → 调执行机 → 写账本；本地未配置或连不上时自动回退平台节点 */
    private String dispatchToLocal(DispatchCommand command) {
        ExecuteRequest request = command.request;
        String executeServiceUrl;
        try {
            executeServiceUrl = executeServiceUrlResolver.resolve(command.userId, command.projectId);
        } catch (IllegalArgumentException e) {
            return fallbackToPlatform(command, null, e);
        }
        ExecuteResponse response;
        try {
            response = executeServiceGateway.asyncExecute(executeServiceUrl, request);
        } catch (RuntimeException e) {
            if (isLocalUnreachable(e)) {
                return fallbackToPlatform(command, executeServiceUrl, e);
            }
            throw e;
        }
        if (response == null || response.getExecutionId() == null) {
            throw new RuntimeException("Execute service 返回无效: " + response);
        }
        // 本地链路成功后才创建批次占位作业：避免回退平台节点时留下 engineVersion 为空的本地占位记录
        if (command.batchId != null && !command.batchId.isBlank() && jobQueueService.findBatchJob(command.batchId) == null) {
            // 本地执行机链路的批次记录：只用于批次收尾时的统计与计划结果回写
            jobQueueService.createJob(command.triggerType, command.batchId, command.planId, command.expectedTotal,
                    command.projectId, command.userId, null);
        }
        if (command.writeRecord) {
            bindReportExecutionId(command, response.getExecutionId());
            insertRecord(command, response.getExecutionId(), executeServiceUrl, "RUNNING", null);
        }
        command.effectiveRoute = Route.LOCAL;
        log.info("[Dispatch] 已提交到本地执行机: caseId={}, executionId={}, engine={}",
                command.caseId, response.getExecutionId(), executeServiceUrl);
        return response.getExecutionId();
    }

    /**
     * 本地执行机不可用（未配置地址或连接失败）时自动切换平台节点：
     * 仅在平台节点已就绪（已发布镜像且配置模型）时回退，否则保留原始本地错误。
     */
    private String fallbackToPlatform(DispatchCommand command, String localUrl, RuntimeException cause) {
        try {
            requirePlatformReady();
        } catch (RuntimeException platformError) {
            log.warn("[Dispatch] 本地执行机不可用且平台节点未就绪，无法自动回退: caseId={}, url={}, localError={}, platformError={}",
                    command.caseId, localUrl, cause.getMessage(), platformError.getMessage());
            throw cause;
        }
        log.warn("[Dispatch] 本地执行机不可用，自动切换平台节点执行: caseId={}, url={}, reason={}",
                command.caseId, localUrl, cause.getMessage());
        command.effectiveRoute = Route.PLATFORM;
        return dispatchToPlatform(command);
    }

    /** 是否属于“本地执行机连不上”（连接拒绝/超时/DNS 等 IO 异常），而非执行机已响应但报错 */
    static boolean isLocalUnreachable(RuntimeException error) {
        Throwable current = error;
        int depth = 0;
        while (current != null && depth++ < 10) {
            if (current instanceof ResourceAccessException || current instanceof IOException) return true;
            if (current.getCause() == current) break;
            current = current.getCause();
        }
        return false;
    }

    /** 平台节点链路：预生成执行 ID → 写 PENDING 账本 → 追加作业项；固定无头，模型由平台下发 */
    String dispatchToPlatform(DispatchCommand command) {
        requirePlatformReady();
        command.effectiveRoute = Route.PLATFORM;
        ExecuteRequest request = command.request;
        String executionId = JobQueueService.newId();
        // 平台节点是标准环境：固定无头，忽略请求里的有头设置
        request.setHeadless(true);
        // 执行节点容器内 localhost 指向容器自己：Kafka 地址为 localhost/127.0.0.1 时改写为宿主机地址
        normalizeKafkaBrokersForContainer(request);
        // 容器里没有引擎自己的模型配置：未下发执行模型时回退为生成模型配置
        if (request.getExecutionModel() == null) {
            request.setExecutionModel(aiConfigService.resolveExecutionModelOrFallback());
        }

        ExecutionJob job;
        boolean newJob = false;
        if (command.batchId != null && !command.batchId.isBlank()) {
            job = jobQueueService.findBatchJob(command.batchId);
            if (job != null && job.getEngineVersion() == null) {
                // 同批次先前有用例走本地成功留下的占位作业：原地升级为平台批次作业
                job = jobQueueService.promoteLocalBatchJob(job, engineImageService.currentImage());
            }
            if (job == null) {
                job = jobQueueService.createJob(command.triggerType, command.batchId, command.planId, command.expectedTotal,
                        command.projectId, command.userId, engineImageService.currentImage());
                newJob = true;
            }
        } else {
            job = jobQueueService.createJob(command.triggerType, null, null, null, command.projectId, command.userId,
                    engineImageService.currentImage());
            newJob = true;
        }
        jobQueueService.appendItem(job, executionId, request);
        bindReportExecutionId(command, executionId);
        insertRecord(command, executionId, null, "PENDING", job.getId());
        // 单用例作业提交即封口，可立即被领取；批次作业等全部用例提交完后由 sealBatch 封口
        if (newJob && (command.batchId == null || command.batchId.isBlank())) {
            jobQueueService.seal(job);
        }
        log.info("[Dispatch] 已入平台作业队列: caseId={}, executionId={}, jobId={}", command.caseId, executionId, job.getId());
        return executionId;
    }

    /** 批次提交完成：封口该批次的作业，节点此后才能领取 */
    public void sealBatch(String batchId) {
        jobQueueService.sealBatch(batchId);
    }

    /**
     * 本地执行机链路上，批量 / 计划内某条用例提交失败：补一条 FAILED 账本记录与失败报告，
     * 让批次进度、合并报告与计划结果把它计入失败（平台节点链路不会出现提交失败）。
     */
    public void recordSubmitFailure(String caseId, String projectId, String batchId, String reason) {
        String executionId = "failed-" + JobQueueService.newId();
        if (batchId != null && !batchId.isBlank() && jobQueueService.findBatchJob(batchId) == null) {
            String resolvedProjectId = projectId != null ? projectId
                    : java.util.Optional.ofNullable(testCaseMapper.selectById(caseId)).map(TestCase::getProjectId).orElse(null);
            jobQueueService.createJob(TRIGGER_BATCH, batchId, null, null, resolvedProjectId, null, null);
        }
        ExecutionRecord record = new ExecutionRecord();
        record.setCaseId(caseId);
        record.setBatchId(batchId);
        record.setExecutionId(executionId);
        record.setStatus("FAILED");
        record.setCreatedAt(LocalDateTime.now());
        record.setUpdatedAt(LocalDateTime.now());
        executionRecordMapper.insert(record);

        // 提交前校验失败（尚未预创建报告）时补建失败报告；计划内用例报告已预创建，不重复创建
        if (executionReportService.findByBatchIdAndCaseId(batchId, caseId) == null) {
            TestCase testCase = testCaseMapper.selectById(caseId);
            Report report = new Report();
            report.setCaseId(caseId);
            report.setBatchId(batchId);
            report.setType(ReportConstants.TYPE_SINGLE);
            report.setStatus(ReportConstants.STATUS_ERROR);
            report.setName(ReportConstants.caseReportName(testCase != null ? testCase.getName() : caseId, LocalDateTime.now()));
            report.setProjectId(testCase != null ? testCase.getProjectId() : projectId);
            report.setDirectoryId(testCase != null ? testCase.getDirectoryId() : null);
            report.setError(reason);
            report.setFinishedAt(LocalDateTime.now());
            report.setCreatedAt(LocalDateTime.now());
            executionReportService.createReport(report);
        }
        log.warn("[Dispatch] 用例提交失败已记账: caseId={}, batchId={}, reason={}", caseId, batchId, reason);
    }

    private void insertRecord(DispatchCommand command, String executionId, String executeServiceUrl, String status, String jobId) {
        ExecutionRecord record = new ExecutionRecord();
        record.setCaseId(command.caseId);
        record.setBatchId(command.batchId);
        record.setExecutionId(executionId);
        record.setExecuteServiceUrl(executeServiceUrl);
        record.setJobId(jobId);
        record.setDispatchedContentHash(command.dispatchedContentHash);
        record.setStatus(status);
        if (command.parameterContext != null) {
            record.setEnvironmentId(command.parameterContext.getEnvironmentId());
            record.setParamsSnapshot(command.parameterContext.toSnapshotJson());
        }
        if (record.getEnvironmentId() == null && command.getReportEnvironmentId() != null) {
            record.setEnvironmentId(command.getReportEnvironmentId());
        }
        record.setCreatedAt(LocalDateTime.now());
        record.setUpdatedAt(LocalDateTime.now());
        executionRecordMapper.insert(record);
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    /** 平台节点容器内 localhost / 127.0.0.1 指向容器自身，无法访问宿主机 Kafka */
    static void normalizeKafkaBrokersForContainer(ExecuteRequest request) {
        if (request == null || request.getKafkaConfig() == null) return;
        String brokers = request.getKafkaConfig().getBrokers();
        String normalized = normalizeKafkaBrokers(brokers);
        if (normalized != null && !normalized.equals(brokers)) {
            request.getKafkaConfig().setBrokers(normalized);
        }
    }

    /**
     * 把 Kafka bootstrap servers 中的 localhost / 127.0.0.1 替换为 host.docker.internal（保留端口与其它地址）。
     * 例：localhost:9092 → host.docker.internal:9092；支持逗号分隔多地址。
     */
    static String normalizeKafkaBrokers(String brokers) {
        if (brokers == null || brokers.isBlank()) return brokers;
        StringBuilder out = new StringBuilder();
        for (String raw : brokers.split(",")) {
            String part = raw.trim();
            if (part.isEmpty()) continue;
            if (part.regionMatches(true, 0, "localhost", 0, "localhost".length())
                    && (part.length() == "localhost".length() || part.charAt("localhost".length()) == ':')) {
                part = "host.docker.internal" + part.substring("localhost".length());
            } else if (part.startsWith("127.0.0.1")
                    && (part.length() == "127.0.0.1".length() || part.charAt("127.0.0.1".length()) == ':')) {
                part = "host.docker.internal" + part.substring("127.0.0.1".length());
            }
            if (out.length() > 0) out.append(',');
            out.append(part);
        }
        return out.length() == 0 ? brokers : out.toString();
    }
}
