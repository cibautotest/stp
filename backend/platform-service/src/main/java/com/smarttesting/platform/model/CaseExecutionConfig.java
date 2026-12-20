package com.smarttesting.platform.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 用例级执行配置（test_cases.execution_config JSON）。
 * 存量用例无配置时按默认值执行：不登录、自然语言执行、有头、开启深度定位；
 * 执行方式默认规则：用户配置了个人执行机地址则本地执行，否则平台节点执行。
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
@Schema(description = "Per-case execution configuration")
public class CaseExecutionConfig {

    public static final String DISPATCH_LOCAL = "LOCAL";
    public static final String DISPATCH_PLATFORM = "PLATFORM";
    public static final String CONCURRENCY_SERIAL = "SERIAL";
    public static final String CONCURRENCY_PARALLEL = "PARALLEL";

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Schema(description = "Dispatch route: LOCAL (local execute service) or PLATFORM (managed node)")
    private String dispatchMode;

    @Schema(description = "Login method id used for this case; empty string means no login")
    private String loginMethodId;

    @Schema(description = "Business execution mode: NLP / YAML / CODE")
    private String executionMode;

    @Schema(description = "Whether browser runs headless (false = headed)")
    private Boolean headless;

    @Schema(description = "Midscene deep locate")
    private Boolean deepLocate;

    @Schema(description = "Midscene replanning cycle limit (1-50); null = Midscene default")
    private Integer replanningCycleLimit;

    @Schema(description = "Placeholder override values (name -> value)")
    private Map<String, String> params;

    @Schema(description = "执行环境 ID（测试计划配置时生效：覆盖计划内用例自己的执行环境；空=沿用各用例自身环境）")
    private String environmentId;

    @Schema(description = "计划内用例执行顺序: SERIAL(串行，默认) / PARALLEL(并行)")
    private String executionConcurrency;

    /** 解析 JSON，非法或空白返回 null（调用方按"未配置"处理） */
    public static CaseExecutionConfig parse(String json) {
        if (json == null || json.isBlank()) return null;
        try {
            return MAPPER.readValue(json, CaseExecutionConfig.class);
        } catch (Exception e) {
            return null;
        }
    }

    /** 序列化为快照 JSON；序列化失败返回 null */
    public static String toJson(CaseExecutionConfig config) {
        if (config == null) return null;
        try {
            return MAPPER.writeValueAsString(config);
        } catch (Exception e) {
            return null;
        }
    }

    public static String normalizeDispatchMode(String mode) {
        if (mode == null) return null;
        String normalized = mode.trim().toUpperCase();
        return DISPATCH_LOCAL.equals(normalized) || DISPATCH_PLATFORM.equals(normalized) ? normalized : null;
    }

    public static CaseExecutionConfig defaults(boolean userHasExecuteServiceUrl) {
        CaseExecutionConfig config = new CaseExecutionConfig();
        config.setDispatchMode(userHasExecuteServiceUrl ? DISPATCH_LOCAL : DISPATCH_PLATFORM);
        config.setLoginMethodId("");
        config.setExecutionMode("NLP");
        config.setHeadless(false);
        config.setDeepLocate(true);
        config.setReplanningCycleLimit(null);
        config.setParams(new LinkedHashMap<>());
        return config;
    }

    /** 已保存配置合并默认值：缺省字段回退默认值，非法值忽略 */
    public static CaseExecutionConfig effective(String json, boolean userHasExecuteServiceUrl) {
        CaseExecutionConfig out = defaults(userHasExecuteServiceUrl);
        CaseExecutionConfig raw = parse(json);
        if (raw == null) return out;
        String dispatchMode = normalizeDispatchMode(raw.getDispatchMode());
        if (dispatchMode != null) out.setDispatchMode(dispatchMode);
        if (raw.getLoginMethodId() != null) out.setLoginMethodId(raw.getLoginMethodId());
        String mode = normalizeExecutionMode(raw.getExecutionMode());
        if (mode != null) out.setExecutionMode(mode);
        if (raw.getHeadless() != null) out.setHeadless(raw.getHeadless());
        if (raw.getDeepLocate() != null) out.setDeepLocate(raw.getDeepLocate());
        Integer limit = raw.getReplanningCycleLimit();
        if (limit != null && limit >= 1 && limit <= 50) out.setReplanningCycleLimit(limit);
        if (raw.getParams() != null && !raw.getParams().isEmpty()) {
            out.setParams(new LinkedHashMap<>(raw.getParams()));
        }
        if (raw.getEnvironmentId() != null && !raw.getEnvironmentId().isBlank()) {
            out.setEnvironmentId(raw.getEnvironmentId().trim());
        }
        String concurrency = normalizeExecutionConcurrency(raw.getExecutionConcurrency());
        if (concurrency != null) out.setExecutionConcurrency(concurrency);
        return out;
    }

    public static String normalizeExecutionMode(String mode) {
        if (mode == null) return null;
        String normalized = mode.trim().toUpperCase();
        return "NLP".equals(normalized) || "YAML".equals(normalized) || "CODE".equals(normalized) ? normalized : null;
    }

    public static String normalizeExecutionConcurrency(String concurrency) {
        if (concurrency == null) return null;
        String normalized = concurrency.trim().toUpperCase();
        return CONCURRENCY_SERIAL.equals(normalized) || CONCURRENCY_PARALLEL.equals(normalized) ? normalized : null;
    }
}
