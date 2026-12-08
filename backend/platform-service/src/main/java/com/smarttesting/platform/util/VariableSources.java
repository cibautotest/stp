package com.smarttesting.platform.util;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 环境变量的来源标记：变量路径 → manual（手工）/ import（文件导入）/ plugin（插件录制）。
 * 来源只用于展示，不参与取值；与变量树分开存储，缺失或非法时一律按手工处理，不影响执行。
 */
public final class VariableSources {

    public static final String MANUAL = "manual";
    public static final String IMPORT = "import";
    public static final String PLUGIN = "plugin";

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private VariableSources() {
    }

    /** 解析来源 JSON 对象；为空、不是对象、值不合法的条目一律丢弃 */
    public static Map<String, String> parse(String json) {
        Map<String, String> out = new LinkedHashMap<>();
        if (json == null || json.isBlank()) return out;
        try {
            Map<String, Object> raw = MAPPER.readValue(json, new TypeReference<Map<String, Object>>() {
            });
            for (Map.Entry<String, Object> e : raw.entrySet()) {
                if (e.getValue() instanceof String && isKnown(String.valueOf(e.getValue()))) {
                    out.put(e.getKey(), String.valueOf(e.getValue()));
                }
            }
        } catch (Exception ignored) {
            // 来源只是展示信息，解析失败按没有记录处理
        }
        return out;
    }

    public static boolean isKnown(String source) {
        return MANUAL.equals(source) || IMPORT.equals(source) || PLUGIN.equals(source);
    }

    /** 不认识的来源一律按手工 */
    public static String orManual(String source) {
        return isKnown(source) ? source : MANUAL;
    }

    /**
     * 让来源表与变量树对齐：只保留仍然存在的路径（按 flat 的顺序），没有记录的路径按手工。
     * baseUrl 来自环境地址字段而不是变量树，不记录来源。
     */
    public static Map<String, String> align(Map<String, String> sources, Map<String, String> flat) {
        Map<String, String> out = new LinkedHashMap<>();
        for (String path : flat.keySet()) {
            if ("baseUrl".equals(path)) continue;
            out.put(path, orManual(sources == null ? null : sources.get(path)));
        }
        return out;
    }

    public static String toJson(Map<String, String> sources) {
        try {
            return MAPPER.writeValueAsString(sources == null ? new LinkedHashMap<>() : sources);
        } catch (Exception e) {
            throw new IllegalArgumentException("变量来源序列化失败", e);
        }
    }
}
