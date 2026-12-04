package com.smarttesting.platform.service;

import com.smarttesting.platform.entity.Environment;
import com.smarttesting.platform.util.PlaceholderScanner;
import com.smarttesting.platform.util.VariablePath;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 参数解析：按 执行传入 > 环境变量 为每个占位符路径取值，产出下发给执行引擎的扁平 params 表与来源信息。
 * 平台只负责"解析"，"渲染"在执行引擎入口完成（见 nested-variable-paths design D4）。
 * 用例参数（default 层）已移除，变量定义全部收敛到环境变量。
 */
@Service
public class ParameterService {

    public static final String SOURCE_OVERRIDE = "override";
    public static final String SOURCE_ENV = "env";

    @Resource
    private EnvironmentService environmentService;

    /** 解析结果 */
    public static class Resolution {
        /** 占位符路径 → 最终值（仅含有值的） */
        private final Map<String, String> values = new LinkedHashMap<>();
        /** 占位符路径 → override / env */
        private final Map<String, String> sources = new LinkedHashMap<>();
        /** 无任何来源的占位符路径 */
        private final List<String> unresolved = new ArrayList<>();
        /** 未解析原因（路径 → 说明），供前端展示 */
        private final Map<String, String> unresolvedReasons = new LinkedHashMap<>();
        /** 占位符路径 → {override: v|null, env: v|null}，供前端展示解析链 */
        private final Map<String, Map<String, String>> levels = new LinkedHashMap<>();
        private String environmentId;
        private String environmentName;

        public Map<String, String> getValues() { return values; }
        public Map<String, String> getSources() { return sources; }
        public List<String> getUnresolved() { return unresolved; }
        public Map<String, String> getUnresolvedReasons() { return unresolvedReasons; }
        public Map<String, Map<String, String>> getLevels() { return levels; }
        public String getEnvironmentId() { return environmentId; }
        public String getEnvironmentName() { return environmentName; }
    }

    /**
     * 纯函数：对 texts 中出现的占位符 + 传入覆盖键 求值。
     *
     * @param overrides 执行请求传入的值；null / 空串视为未传入
     * @param envVars   环境变量（已扁平化，含 baseUrl）
     * @param texts     参与扫描的文本（nlp / yaml / script / url / 登录方式字段）
     */
    public static Resolution resolve(Map<String, String> overrides, Map<String, String> envVars,
                                    Collection<String> texts) {
        Resolution r = new Resolution();
        Map<String, String> ov = sanitizeOverrides(overrides);
        Map<String, String> env = envVars == null ? Map.of() : envVars;

        // 候选：文本中的占位符（决定 unresolved）∪ 覆盖键
        Set<String> referenced = new LinkedHashSet<>();
        if (texts != null) {
            for (String t : texts) referenced.addAll(PlaceholderScanner.names(t));
        }
        Set<String> candidates = new LinkedHashSet<>(referenced);
        candidates.addAll(ov.keySet());

        for (String name : candidates) {
            Map<String, String> level = new LinkedHashMap<>();
            String o = ov.get(name);
            String e = env.get(name);
            level.put(SOURCE_OVERRIDE, o);
            level.put(SOURCE_ENV, e);
            r.levels.put(name, level);
            if (o != null) {
                r.values.put(name, o);
                r.sources.put(name, SOURCE_OVERRIDE);
            } else if (e != null) {
                r.values.put(name, e);
                r.sources.put(name, SOURCE_ENV);
            } else if (referenced.contains(name)) {
                r.unresolved.add(name);
                r.unresolvedReasons.put(name, reasonOf(name));
            }
        }
        return r;
    }

    /** 未解析原因：语法非法优先，其次"路径不存在或无值" */
    private static String reasonOf(String name) {
        String syntax = VariablePath.invalidReason(name);
        if (syntax != null) return VariablePath.REASON_SYNTAX + "：" + syntax;
        return VariablePath.REASON_MISSING;
    }

    /** 去掉 null / 空串的覆盖项（前端留空 = 不覆盖） */
    public static Map<String, String> sanitizeOverrides(Map<String, String> overrides) {
        Map<String, String> out = new LinkedHashMap<>();
        if (overrides == null) return out;
        for (Map.Entry<String, String> e : overrides.entrySet()) {
            if (e.getKey() != null && !e.getKey().isBlank() && e.getValue() != null && !e.getValue().isEmpty()) {
                out.put(e.getKey().trim(), e.getValue());
            }
        }
        return out;
    }

    /**
     * 按项目解析：环境 = 指定 ID（须属于项目，否则 IllegalArgumentException）→ 无环境。
     */
    public Resolution resolveForProject(String projectId, String environmentId,
                                        Map<String, String> overrides, Collection<String> texts) {
        Environment env = projectId == null ? null : environmentService.resolveEffective(projectId, environmentId);
        return resolveForEnvironment(env, overrides, texts);
    }

    public Resolution resolveForEnvironment(Environment env, Map<String, String> overrides,
                                            Collection<String> texts) {
        Resolution r = resolve(overrides, EnvironmentService.variablesOf(env), texts);
        if (env != null) {
            r.environmentId = env.getId();
            r.environmentName = env.getName();
        }
        return r;
    }
}
