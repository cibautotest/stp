package com.smarttesting.platform.util;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 用例变量（{@code test_cases.case_variables}）：与环境变量同构的嵌套 JSON 变量表。
 * 设计见 openspec/changes/case-variables/design.md：
 * - D1 校验规则沿用 {@link VariablePath}（顶层对象、key 字符集、结构上限、叶子统一转字符串）；
 * - D2 {@code case} / {@code env} 是两套变量（用例变量 / 环境变量）的保留顶层名：占位符以它们开头表示来源，
 *   变量自身若再用这两个名字会让"取用例变量里名为 case 的对象"与"来源前缀"无法区分；
 * - D3 占位符名 = {@code 来源前缀 + "." + 变量路径}，前缀只在名字后还有内容时才成立。
 */
public final class CaseVariables {

    /** 用例变量引用前缀 */
    public static final String CASE_PREFIX = "case";
    /** 环境变量引用前缀 */
    public static final String ENV_PREFIX = "env";

    private static final List<String> RESERVED = List.of(CASE_PREFIX, ENV_PREFIX);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private CaseVariables() {
    }

    /** 带来源的变量名：source 为 case / env，path 为去掉前缀后的变量路径 */
    public static final class Qualified {
        private final String source;
        private final String path;

        Qualified(String source, String path) {
            this.source = source;
            this.path = path;
        }

        public String getSource() { return source; }
        public String getPath() { return path; }
    }

    /**
     * 拆分带前缀的占位符名：{@code case.订单.编号} → (case, 订单.编号)。
     * 单独的 {@code case} / {@code env}，或不以这两个名字开头时返回 null（按不带前缀处理）。
     */
    public static Qualified split(String name) {
        if (name == null) return null;
        for (String prefix : RESERVED) {
            if (name.startsWith(prefix + ".") && name.length() > prefix.length() + 1) {
                return new Qualified(prefix, name.substring(prefix.length() + 1));
            }
        }
        return null;
    }

    /** 是否带来源前缀 */
    public static boolean isQualified(String name) {
        return split(name) != null;
    }

    /** 拼出带前缀的变量名 */
    public static String qualify(String source, String path) {
        return source + "." + path;
    }

    /** 顶层名是否为保留名（case / env） */
    public static boolean isReserved(String key) {
        return key != null && RESERVED.contains(key);
    }

    /**
     * 保留名校验：顶层出现 case / env 时返回给用户看的原因，否则 null。
     * 环境变量与用例变量保存时都要调用。
     */
    public static String reservedReason(Object root) {
        if (!(root instanceof Map)) return null;
        for (Object key : ((Map<?, ?>) root).keySet()) {
            if (isReserved(String.valueOf(key))) {
                return "变量名 " + key + " 是保留名（" + CASE_PREFIX + " 表示用例变量、" + ENV_PREFIX
                        + " 表示环境变量的引用前缀），请换一个名字";
            }
        }
        return null;
    }

    /** 解析变量 JSON；非法 JSON 抛 IllegalArgumentException */
    static Object parseRoot(String json) {
        try {
            return MAPPER.readValue(json, Object.class);
        } catch (Exception e) {
            throw new IllegalArgumentException("用例变量必须是合法的 JSON 对象");
        }
    }

    static String toJson(Object root) {
        try {
            return MAPPER.writeValueAsString(root);
        } catch (Exception e) {
            throw new IllegalArgumentException("用例变量序列化失败", e);
        }
    }

    /**
     * 校验并规范化用例变量 JSON：规则同环境变量，另外顶层名不能是保留名。
     * 空白返回 null（表示没有用例变量）；{@code {}} 原样保留（表示清空）。
     */
    public static String normalize(String json) {
        if (json == null || json.isBlank()) return null;
        if (json.length() > VariablePath.MAX_JSON_LENGTH) {
            throw new IllegalArgumentException("用例变量 JSON 长度不能超过 " + VariablePath.MAX_JSON_LENGTH);
        }
        Object root = VariablePath.normalize(parseRoot(json));
        VariablePath.validate(root);
        String reserved = reservedReason(root);
        if (reserved != null) throw new IllegalArgumentException(reserved);
        String text = toJson(root);
        if (text.length() > VariablePath.MAX_JSON_LENGTH) {
            throw new IllegalArgumentException("用例变量 JSON 长度不能超过 " + VariablePath.MAX_JSON_LENGTH);
        }
        return text;
    }

    /**
     * 用例变量扁平路径表（path → 叶子字符串）；未定义、空白或解析失败时返回空表，不阻断执行。
     */
    public static Map<String, String> variablesOf(String json) {
        Map<String, String> out = new LinkedHashMap<>();
        if (json == null || json.isBlank()) return out;
        try {
            return VariablePath.flatten(VariablePath.normalize(parseRoot(json)));
        } catch (RuntimeException e) {
            return out;
        }
    }

    /**
     * 来源表与变量树对齐：只保留仍然存在的路径，没有记录的按手工；{@code baseUrl} 不是环境字段，不跳过。
     */
    public static String alignSources(String sourcesJson, Map<String, String> flat) {
        Map<String, String> sources = new LinkedHashMap<>();
        if (sourcesJson != null && !sourcesJson.isBlank()) {
            try {
                Map<?, ?> raw = MAPPER.readValue(sourcesJson, Map.class);
                for (Map.Entry<?, ?> e : raw.entrySet()) {
                    Object v = e.getValue();
                    if (v instanceof String && VariableSources.isKnown((String) v)) {
                        sources.put(String.valueOf(e.getKey()), (String) v);
                    }
                }
            } catch (Exception ignored) {
                // 来源只是展示信息，解析失败按没有记录处理
            }
        }
        Map<String, String> out = new LinkedHashMap<>();
        for (String path : flat.keySet()) {
            out.put(path, VariableSources.orManual(sources.get(path)));
        }
        return VariableSources.toJson(out);
    }
}
