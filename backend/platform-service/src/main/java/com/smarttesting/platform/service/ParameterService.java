package com.smarttesting.platform.service;

import com.smarttesting.platform.entity.Environment;
import com.smarttesting.platform.util.CaseVariables;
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
 * 参数解析：按下发文本里的占位符写法取值，产出下发给执行引擎的参数表与来源信息。
 * 平台只负责"解析"，"渲染"在执行引擎入口完成（见 nested-variable-paths design D4、case-variables design D3）。
 * 参数表以占位符原文为键：
 * - {@code ${case.P}} → 执行传入（键 case.P）> 用例变量 P；
 * - {@code ${env.P}}   → 执行传入（键 env.P）> 环境变量 P；
 * - {@code ${P}}（不带前缀，存量写法）→ 执行传入（键 P）> 环境变量 P，不回退到用例变量。
 */
@Service
public class ParameterService {

    public static final String SOURCE_OVERRIDE = "override";
    public static final String SOURCE_ENV = "env";
    public static final String SOURCE_CASE = "case";

    @Resource
    private EnvironmentService environmentService;

    /** 解析结果 */
    public static class Resolution {
        /** 占位符原文 → 最终值（仅含有值的） */
        private final Map<String, String> values = new LinkedHashMap<>();
        /** 占位符原文 → override / env / case */
        private final Map<String, String> sources = new LinkedHashMap<>();
        /** 无任何来源的占位符原文 */
        private final List<String> unresolved = new ArrayList<>();
        /** 未解析原因（占位符原文 → 说明），供前端展示 */
        private final Map<String, String> unresolvedReasons = new LinkedHashMap<>();
        /** 占位符原文 → {override: v|null, env: v|null, case: v|null}，供前端展示解析链 */
        private final Map<String, Map<String, String>> levels = new LinkedHashMap<>();
        /**
         * 不带前缀的占位符在环境里没有、用例变量里有同路径时给出的改写建议：
         * 占位符原文 → 建议改写成的带前缀名字（如 nope → case.nope）
         */
        private final Map<String, String> suggestions = new LinkedHashMap<>();
        private String environmentId;
        private String environmentName;

        public Map<String, String> getValues() { return values; }
        public Map<String, String> getSources() { return sources; }
        public List<String> getUnresolved() { return unresolved; }
        public Map<String, String> getUnresolvedReasons() { return unresolvedReasons; }
        public Map<String, Map<String, String>> getLevels() { return levels; }
        public Map<String, String> getSuggestions() { return suggestions; }
        public String getEnvironmentId() { return environmentId; }
        public String getEnvironmentName() { return environmentName; }
    }

    /** 无用例变量时的解析（存量行为） */
    public static Resolution resolve(Map<String, String> overrides, Map<String, String> envVars,
                                     Collection<String> texts) {
        return resolve(overrides, envVars, Map.of(), texts);
    }

    /**
     * 纯函数：对 texts 中出现的占位符 + 传入覆盖键 求值。
     *
     * @param overrides 执行请求传入的值（键为占位符原文）；null / 空串视为未传入
     * @param envVars   环境变量（已扁平化，含 baseUrl）
     * @param caseVars  用例变量（已扁平化）
     * @param texts     参与扫描的文本（nlp / yaml / script / url / 登录方式字段）
     */
    public static Resolution resolve(Map<String, String> overrides, Map<String, String> envVars,
                                     Map<String, String> caseVars, Collection<String> texts) {
        Resolution r = new Resolution();
        Map<String, String> ov = sanitizeOverrides(overrides);
        Map<String, String> env = envVars == null ? Map.of() : envVars;
        Map<String, String> cs = caseVars == null ? Map.of() : caseVars;

        // 候选：文本中的占位符（决定 unresolved）∪ 覆盖键
        Set<String> referenced = new LinkedHashSet<>();
        if (texts != null) {
            for (String t : texts) referenced.addAll(PlaceholderScanner.names(t));
        }
        Set<String> candidates = new LinkedHashSet<>(referenced);
        candidates.addAll(ov.keySet());

        for (String name : candidates) {
            CaseVariables.Qualified q = CaseVariables.split(name);
            String source = q == null ? SOURCE_ENV : q.getSource();
            // 查表用的变量路径：不带前缀与 env. 都查环境变量，case. 查用例变量
            String path = q == null ? name : q.getPath();
            String o = ov.get(name);
            String e = SOURCE_CASE.equals(source) ? null : env.get(path);
            String c = SOURCE_CASE.equals(source) ? cs.get(path) : null;

            Map<String, String> level = new LinkedHashMap<>();
            level.put(SOURCE_OVERRIDE, o);
            level.put(SOURCE_ENV, e);
            level.put(SOURCE_CASE, c);
            r.levels.put(name, level);

            if (o != null) {
                r.values.put(name, o);
                r.sources.put(name, SOURCE_OVERRIDE);
            } else if (SOURCE_CASE.equals(source) ? c != null : e != null) {
                r.values.put(name, SOURCE_CASE.equals(source) ? c : e);
                r.sources.put(name, source);
            } else if (referenced.contains(name)) {
                r.unresolved.add(name);
                r.unresolvedReasons.put(name, reasonOf(path));
                // 不带前缀的引用只查环境变量；用例变量里有同路径时提示改写，不自动回退
                if (q == null && cs.containsKey(path)) {
                    r.suggestions.put(name, CaseVariables.qualify(SOURCE_CASE, path));
                }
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
        return resolveForProject(projectId, environmentId, overrides, null, texts);
    }

    /** 同上，并带上用例变量（页面草稿或已保存的 JSON） */
    public Resolution resolveForProject(String projectId, String environmentId, Map<String, String> overrides,
                                        String caseVariables, Collection<String> texts) {
        Environment env = projectId == null ? null : environmentService.resolveEffective(projectId, environmentId);
        return resolveForEnvironment(env, overrides, caseVariables, texts);
    }

    public Resolution resolveForEnvironment(Environment env, Map<String, String> overrides,
                                            Collection<String> texts) {
        return resolveForEnvironment(env, overrides, null, texts);
    }

    public Resolution resolveForEnvironment(Environment env, Map<String, String> overrides, String caseVariables,
                                            Collection<String> texts) {
        Resolution r = resolve(overrides, EnvironmentService.variablesOf(env),
                CaseVariables.variablesOf(caseVariables), texts);
        if (env != null) {
            r.environmentId = env.getId();
            r.environmentName = env.getName();
        }
        return r;
    }
}
