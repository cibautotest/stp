package com.smarttesting.platform.util;

import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * 用例步骤级补充上下文（test_cases.step_contexts）。
 *
 * 存储为 JSON 稀疏对象：{"<nlp 非空行 0-based 序号>": "<context 文本>"}。
 * 业务描述 nlp 保持纯净，上下文独立校验；执行时仅 NLP 模式逐行带给 Midscene（YAML 模式以 yamlFlow 内 flow item 的 context 为准）。
 */
public final class StepContexts {

    /** 单步上下文长度上限（字符） */
    public static final int MAX_CONTEXT_LENGTH = 2000;
    /** 用例全部步骤上下文序列化后的 JSON 长度上限（字符） */
    public static final int MAX_JSON_LENGTH = 20000;

    private static final Pattern KEY_PATTERN = Pattern.compile("\\d{1,9}");

    private StepContexts() {
    }

    /** nlp 的非空行（trim 后非空），顺序与引擎逐行执行的步骤序号一致 */
    public static List<String> nonEmptyLines(String nlp) {
        if (nlp == null || nlp.isEmpty()) return Collections.emptyList();
        List<String> lines = new ArrayList<>();
        for (String line : nlp.split("\\R", -1)) {
            String trimmed = line.trim();
            if (!trimmed.isEmpty()) lines.add(trimmed);
        }
        return lines;
    }

    /** nlp 的非空行数（即步骤级 context 的有效序号范围 [0, count)） */
    public static int countNonEmptyLines(String nlp) {
        return nonEmptyLines(nlp).size();
    }

    /**
     * 严格校验并规范化（用于写入与接口入参）：
     * trim 值、丢弃空值、键规范化为十进制数字、按键数字升序输出；
     * 非法 JSON / 非对象 / 非字符串值 / 非法键 / 越界键 / 单步超 2000 / 整体超 20000 均抛 IllegalArgumentException。
     */
    public static Map<Integer, String> normalize(String json, int nonEmptyLineCount) {
        if (json == null || json.trim().isEmpty()) return new TreeMap<>();
        Map<Integer, String> parsed = parseObjectStrict(json);
        Map<Integer, String> out = new TreeMap<>();
        for (Map.Entry<Integer, String> e : parsed.entrySet()) {
            int index = e.getKey();
            String value = e.getValue() == null ? "" : e.getValue().trim();
            if (value.isEmpty()) continue;
            if (value.length() > MAX_CONTEXT_LENGTH) {
                throw new IllegalArgumentException("单个步骤上下文长度不能超过 " + MAX_CONTEXT_LENGTH + " 字符");
            }
            if (index < 0 || index >= nonEmptyLineCount) {
                throw new IllegalArgumentException("步骤上下文序号越界: " + index + "（当前共 " + nonEmptyLineCount + " 个步骤）");
            }
            out.put(index, value);
        }
        if (toJson(out).length() > MAX_JSON_LENGTH) {
            throw new IllegalArgumentException("步骤上下文总长度不能超过 " + MAX_JSON_LENGTH + " 字符");
        }
        return out;
    }

    /** 宽松解析（用于展示/变量引用扫描/迁移旧数据）：容忍脏数据，忽略非法项，不抛异常 */
    public static Map<Integer, String> parseLenient(String json) {
        if (json == null || json.trim().isEmpty()) return new TreeMap<>();
        Map<Integer, String> out = new TreeMap<>();
        try {
            JSONObject obj = JSONUtil.parseObj(json);
            if (obj == null) return out;
            for (Map.Entry<String, Object> e : obj.entrySet()) {
                Integer index = parseKey(e.getKey());
                Object raw = e.getValue();
                if (index == null || !(raw instanceof String)) continue;
                String value = ((String) raw).trim();
                if (!value.isEmpty()) out.put(index, value);
            }
        } catch (Exception ignored) {
            // 旧数据/手工写入的非法 JSON：按无上下文处理，不阻断读取
        }
        return out;
    }

    /** 供变量引用扫描使用的 context 文本列表（宽松解析，容忍脏数据） */
    public static List<String> valuesLenient(String json) {
        return new ArrayList<>(parseLenient(json).values());
    }

    /** 序列化为规范 JSON（键按数字升序；空映射输出 "{}"） */
    public static String toJson(Map<Integer, String> contexts) {
        if (contexts == null || contexts.isEmpty()) return "{}";
        TreeMap<Integer, String> sorted = new TreeMap<>(contexts);
        StringBuilder sb = new StringBuilder("{");
        boolean first = true;
        for (Map.Entry<Integer, String> e : sorted.entrySet()) {
            if (e.getValue() == null || e.getValue().trim().isEmpty()) continue;
            if (!first) sb.append(',');
            first = false;
            sb.append('"').append(e.getKey()).append("\":\"").append(escapeJson(e.getValue().trim())).append('"');
        }
        sb.append('}');
        return sb.toString();
    }

    /** 序列化并校验总长度（用于写入前兜底） */
    public static String toJsonChecked(Map<Integer, String> contexts) {
        String json = toJson(contexts);
        if (json.length() > MAX_JSON_LENGTH) {
            throw new IllegalArgumentException("步骤上下文总长度不能超过 " + MAX_JSON_LENGTH + " 字符");
        }
        return json;
    }

    /**
     * 按行匹配迁移上下文：oldNlp → newNlp。
     * 规则：完全相同的行保留；两锚点之间行数相等的修改区间按位置沿用原行；
     * 行数不等的区间（插入/删除/拆分）丢弃该区间上下文，不猜测归属。
     */
    public static Map<Integer, String> migrate(String oldJson, String oldNlp, String newNlp) {
        Map<Integer, String> oldContexts = parseLenient(oldJson);
        if (oldContexts.isEmpty()) return new TreeMap<>();
        List<String> oldLines = nonEmptyLines(oldNlp);
        List<String> newLines = nonEmptyLines(newNlp);
        if (oldLines.isEmpty() || newLines.isEmpty()) return new TreeMap<>();

        int m = oldLines.size();
        int n = newLines.size();
        // LCS（最长公共子序列）匹配文本完全相同的行作为锚点
        int[][] dp = new int[m + 1][n + 1];
        for (int i = m - 1; i >= 0; i--) {
            for (int j = n - 1; j >= 0; j--) {
                if (oldLines.get(i).equals(newLines.get(j))) {
                    dp[i][j] = dp[i + 1][j + 1] + 1;
                } else {
                    dp[i][j] = Math.max(dp[i + 1][j], dp[i][j + 1]);
                }
            }
        }
        List<int[]> anchors = new ArrayList<>();
        int i = 0, j = 0;
        while (i < m && j < n) {
            if (oldLines.get(i).equals(newLines.get(j))) {
                anchors.add(new int[]{i, j});
                i++;
                j++;
            } else if (dp[i + 1][j] >= dp[i][j + 1]) {
                i++;
            } else {
                j++;
            }
        }
        anchors.add(new int[]{m, n});

        Map<Integer, String> out = new TreeMap<>();
        int prevOld = -1, prevNew = -1;
        for (int[] anchor : anchors) {
            int oi = anchor[0], nj = anchor[1];
            int oldGap = oi - prevOld - 1;
            int newGap = nj - prevNew - 1;
            if (oldGap > 0 && oldGap == newGap) {
                for (int k = 0; k < oldGap; k++) {
                    copyContext(oldContexts, prevOld + 1 + k, prevNew + 1 + k, out);
                }
            }
            if (oi < m) {
                copyContext(oldContexts, oi, nj, out);
            }
            prevOld = oi;
            prevNew = nj;
        }
        return out;
    }

    /** 迁移并返回规范 JSON（宽松：无有效上下文时返回 "{}"） */
    public static String migrateJson(String oldJson, String oldNlp, String newNlp) {
        return toJson(migrate(oldJson, oldNlp, newNlp));
    }

    private static void copyContext(Map<Integer, String> oldContexts, int oldIndex, int newIndex, Map<Integer, String> out) {
        String context = oldContexts.get(oldIndex);
        if (context == null) return;
        String trimmed = context.trim();
        if (!trimmed.isEmpty()) out.put(newIndex, trimmed);
    }

    private static Map<Integer, String> parseObjectStrict(String json) {
        String trimmed = json.trim();
        if (!trimmed.startsWith("{") || !trimmed.endsWith("}")) {
            throw new IllegalArgumentException("stepContexts 必须是 JSON 对象，例如 {\"0\":\"补充上下文\"}");
        }
        JSONObject obj;
        try {
            obj = JSONUtil.parseObj(trimmed);
        } catch (Exception e) {
            throw new IllegalArgumentException("stepContexts 不是合法的 JSON 对象");
        }
        if (obj == null) {
            throw new IllegalArgumentException("stepContexts 不是合法的 JSON 对象");
        }
        Map<Integer, String> out = new TreeMap<>();
        for (Map.Entry<String, Object> e : obj.entrySet()) {
            Integer index = parseKey(e.getKey());
            if (index == null) {
                throw new IllegalArgumentException("stepContexts 的键必须是步骤序号（非负整数）: " + e.getKey());
            }
            Object raw = e.getValue();
            if (raw == null || !(raw instanceof String)) {
                throw new IllegalArgumentException("stepContexts 的值必须是字符串: 键 " + e.getKey());
            }
            if (out.containsKey(index)) {
                throw new IllegalArgumentException("stepContexts 存在重复的步骤序号: " + index);
            }
            out.put(index, (String) raw);
        }
        return out;
    }

    private static Integer parseKey(String key) {
        if (key == null || !KEY_PATTERN.matcher(key).matches()) return null;
        try {
            return Integer.parseInt(key);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String escapeJson(String text) {
        StringBuilder sb = new StringBuilder(text.length() + 16);
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                case '\b': sb.append("\\b"); break;
                case '\f': sb.append("\\f"); break;
                default:
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
            }
        }
        return sb.toString();
    }
}
