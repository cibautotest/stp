package com.smarttesting.platform.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import javax.validation.Valid;
import javax.validation.constraints.Max;
import javax.validation.constraints.Min;
import javax.validation.constraints.NotBlank;
import javax.validation.constraints.Pattern;
import javax.validation.constraints.Size;
import java.util.Map;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Execute Service async execution request")
public class ExecuteRequest {

    @NotBlank(message = "id is required")
    @Size(max = 64, message = "id length must be at most 64")
    @Schema(description = "Case ID", requiredMode = Schema.RequiredMode.REQUIRED, example = "1234567890", maxLength = 64)
    private String id;

    @NotBlank(message = "name is required")
    @Size(max = 100, message = "name length must be at most 100")
    @Schema(description = "Case name", requiredMode = Schema.RequiredMode.REQUIRED, maxLength = 100)
    private String name;

    @Size(max = 200000, message = "yamlScript length must be at most 200000")
    @Schema(description = "YAML script content", maxLength = 200000)
    private String yamlScript;

    @Size(max = 20000, message = "nlp length must be at most 20000")
    @Schema(description = "Natural-language test instruction", maxLength = 20000)
    private String nlp;

    @Min(value = 1000, message = "timeout must be at least 1000 ms")
    @Max(value = 1800000, message = "timeout must be at most 1800000 ms")
    @Schema(description = "Timeout in milliseconds", example = "60000", minimum = "1000", maximum = "1800000")
    private Integer timeout;

    @Schema(description = "Whether browser runs in headless mode", example = "true")
    private Boolean headless;

    @Schema(description = "Midscene deep locate for each step (more accurate element location, slower)", example = "false")
    private Boolean deepLocate;

    @Min(value = 1, message = "replanningCycleLimit must be at least 1")
    @Max(value = 50, message = "replanningCycleLimit must be at most 50")
    @Schema(description = "Midscene replanning cycle limit per step; null = Midscene default", minimum = "1", maximum = "50")
    private Integer replanningCycleLimit;

    @Size(max = 500000, message = "cacheContent length must be at most 500000")
    @Schema(description = "Midscene UI cache content", maxLength = 500000)
    private String cacheContent;

    @Valid
    @Schema(description = "Execution model carried from the platform; omitted when the platform has no execution model configured")
    private ExecutionModel executionModel;

    @Pattern(regexp = "NLP|YAML|CODE|nlp|yaml|code", message = "executionMode must be NLP, YAML or CODE")
    @Schema(description = "Execution mode", allowableValues = {"NLP", "YAML", "CODE"})
    private String executionMode;

    @Size(max = 200000, message = "script length must be at most 200000")
    @Schema(description = "Recorded Playwright script to run directly (CODE mode only, async function run(stp))", maxLength = 200000)
    private String script;

    @Pattern(regexp = "ERROR|ALL|error|all", message = "screenshotMode must be ERROR or ALL")
    @Schema(description = "CODE mode step screenshot mode: ERROR (failed/AI-fallback steps only, default) or ALL (every step)", allowableValues = {"ERROR", "ALL"})
    private String screenshotMode;

    @Schema(description = "Whether to inject SkyWalking SW8 and traffic tagging headers")
    private Boolean trafficTaggingEnabled;

    @Valid
    @Schema(description = "Kafka API exchange observation config")
    private KafkaConfig kafkaConfig;

    @Valid
    @Schema(description = "Reusable login method payload (null means no login)")
    private LoginMethodPayload loginMethod;

    @Size(max = 1000, message = "targetUrl length must be at most 1000")
    @Schema(description = "Target page URL for NLP mode (navigate before executing steps)", maxLength = 1000)
    private String targetUrl;

    @Schema(description = "Per-step supplementary context (key = 0-based non-empty NLP line index, value = context); NLP mode only")
    private Map<String, String> stepContexts;

    @Valid
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @Schema(description = "Unified structured steps (single source of truth); NLP mode opType-dispatched. Absent for legacy NLP cases (engine falls back to per-line aiAct).")
    private java.util.List<StepPayload> steps;

    @Schema(description = "Resolved parameter values (name → value) for ${name} placeholders. The execute service renders nlp / yamlScript / script / targetUrl / loginMethod fields with it. Absent when the case has no placeholders.")
    private Map<String, String> params;

    /** 环境域名解析映射快照（域名 → IPv4）：仅平台节点作业容器消费（agent 注入 --add-host），本地执行机忽略 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @Schema(description = "Environment domain resolution snapshot (domain → IPv4) for platform-node job containers; ignored by the execute engine and local executors")
    private Map<String, String> hostMapping;

    @Size(max = 64, message = "cacheKey length must be at most 64")
    @Schema(description = "Cache shard key for parameterized cases (env_{environmentId} / base); null = legacy single cache", maxLength = 64)
    private String cacheKey;

    @Size(max = 64, message = "reportId length must be at most 64")
    @Schema(description = "平台预创建的报告ID（执行端 started / 终态回调原样带回）", maxLength = 64)
    private String reportId;

    @Pattern(regexp = "SERIAL|PARALLEL|serial|parallel", message = "executionConcurrency must be SERIAL or PARALLEL")
    @Schema(description = "计划内执行顺序：SERIAL 串行（默认）/ PARALLEL 并行")
    private String executionConcurrency;

    @Size(max = 128, message = "serialGroupKey length must be at most 128")
    @Schema(description = "串行分组键：执行端保证同组用例前一执行完才执行下一个", maxLength = 128)
    private String serialGroupKey;

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Schema(description = "Login method payload for pre-login stage")
    public static class LoginMethodPayload {
        @Size(max = 64, message = "id length must be at most 64")
        @Schema(description = "Login method ID (used as cache id suffix)", maxLength = 64)
        private String id;

        @Size(max = 16, message = "type length must be at most 16")
        @Schema(description = "Login type: none / cas / local", maxLength = 16)
        private String type;

        @Size(max = 512, message = "loginUrl length must be at most 512")
        @Schema(description = "Login page URL", maxLength = 512)
        private String loginUrl;

        @Size(max = 128, message = "username length must be at most 128")
        @Schema(description = "Account username", maxLength = 128)
        private String username;

        @Size(max = 256, message = "password length must be at most 256")
        @Schema(description = "Account password", maxLength = 256)
        private String password;

        @Size(max = 20000, message = "stepsNlp length must be at most 20000")
        @Schema(description = "Extra login steps in natural language", maxLength = 20000)
        private String stepsNlp;

        @Size(max = 200000, message = "yamlScript length must be at most 200000")
        @Schema(description = "Pre-generated login YAML script", maxLength = 200000)
        private String yamlScript;

        @Size(max = 500000, message = "loginMethod.cacheContent length must be at most 500000")
        @Schema(description = "Login cache content carried from the platform (Midscene cache YAML); omitted when the platform has none",
                maxLength = 500000)
        private String cacheContent;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Schema(description = "Execution model applied by the execute engine (mapped to Midscene model env vars)")
    public static class ExecutionModel {
        @Size(max = 255, message = "baseUrl length must be at most 255")
        @Schema(description = "API base URL", maxLength = 255)
        private String baseUrl;

        @Size(max = 512, message = "apiKey length must be at most 512")
        @Schema(description = "API key", maxLength = 512)
        private String apiKey;

        @NotBlank(message = "modelName is required")
        @Size(max = 100, message = "modelName length must be at most 100")
        @Schema(description = "Model name", requiredMode = Schema.RequiredMode.REQUIRED, maxLength = 100)
        private String modelName;

        @Size(max = 50, message = "modelFamily length must be at most 50")
        @Schema(description = "Midscene model family id, e.g. qwen3-vl", maxLength = 50)
        private String modelFamily;

        @Size(max = 255, message = "visionBaseUrl length must be at most 255")
        @Schema(description = "Vision (insight) model API base URL; omitted when vision model is not configured", maxLength = 255)
        private String visionBaseUrl;

        @Size(max = 512, message = "visionApiKey length must be at most 512")
        @Schema(description = "Vision (insight) model API key", maxLength = 512)
        private String visionApiKey;

        @Size(max = 100, message = "visionModelName length must be at most 100")
        @Schema(description = "Vision (insight) model name; omitted when vision model is not configured", maxLength = 100)
        private String visionModelName;

        @Size(max = 50, message = "visionModelFamily length must be at most 50")
        @Schema(description = "Vision (insight) model family id, e.g. qwen3-vl", maxLength = 50)
        private String visionModelFamily;

        /** 兼容只传四项执行规划模型的既有构造调用 */
        public ExecutionModel(String baseUrl, String apiKey, String modelName, String modelFamily) {
            this.baseUrl = baseUrl;
            this.apiKey = apiKey;
            this.modelName = modelName;
            this.modelFamily = modelFamily;
        }
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Schema(description = "Kafka config")
    public static class KafkaConfig {
        @Schema(description = "Whether Kafka publishing is enabled")
        private Boolean enabled;

        @Size(max = 1000, message = "brokers length must be at most 1000")
        @Schema(description = "Kafka bootstrap servers", maxLength = 1000)
        private String brokers;

        @Size(max = 200, message = "topic length must be at most 200")
        @Schema(description = "Kafka topic", maxLength = 200)
        private String topic;

        @Size(max = 100, message = "clientId length must be at most 100")
        @Schema(description = "Kafka client ID", maxLength = 100)
        private String clientId;

        @Size(max = 100, message = "username length must be at most 100")
        @Schema(description = "Kafka username", maxLength = 100)
        private String username;

        @Size(max = 512, message = "password length must be at most 512")
        @Schema(description = "Kafka password", maxLength = 512)
        private String password;
    }
}
