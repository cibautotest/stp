package com.smarttesting.platform.util;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 变量路径工具（平台侧）。语法与规则见 openspec/changes/nested-variable-paths/design.md D2 / D3：
 * - 路径 = key ( "." key | "[" index "]" )*，index 从 0 起、禁前导零与负数；
 * - key 禁止 . [ ] ( ) " ' ` \ $ { }，长度 1~100，允许中文 / 空格 / 全角括号；
 * - 顶层必须是 JSON 对象；叶子保留原类型，null 视为无值；
 * - 上限：叶子 ≤ 500、深度 ≤ 10、单数组长度 ≤ 200、单值 ≤ 1000 字符、JSON ≤ 200000 字符。
 * 引擎侧对应实现：execute-service/src/core/placeholder.ts；前端对应实现：frontend/src/utils/placeholder.ts。
 */
public final class VariablePath {

    public static final int MAX_KEY_LENGTH = 100;
    public static final int MAX_PATH_LENGTH = 200;
    public static final int MAX_LEAVES = 500;
    public static final int MAX_DEPTH = 10;
    public static final int MAX_ARRAY_LENGTH = 200;
    public static final int MAX_VALUE_LENGTH = 1000;
    public static final int MAX_JSON_LENGTH = 200000;

    /** key 中禁止出现的字符（会与路径语法或 JS 模板字符串冲突） */
    public static final String FORBIDDEN_KEY_CHARS = ".[]()\"'`\\${}";

    /** 路径求值失败原因前缀（与前端一致） */
    public static final String REASON_SYNTAX = "语法非法";
    public static final String REASON_MISSING = "路径不存在或无值";

    private VariablePath() {
    }

    // ── 路径语法 ──

    /** key 是否合法；合法返回 null，否则返回原因 */
    public static String keyInvalidReason(String key) {
        if (key == null || key.isEmpty()) return "变量名不能为空";
        if (key.trim().isEmpty()) return "变量名不能全为空格";
        if (key.length() > MAX_KEY_LENGTH) return "变量名长度不能超过 " + MAX_KEY_LENGTH + "：" + key;
        for (int i = 0; i < key.length(); i++) {
            char c = key.charAt(i);
            if (FORBIDDEN_KEY_CHARS.indexOf(c) >= 0) {
                return "变量名不能包含字符 '" + c + "'：" + key + "（禁止 " + FORBIDDEN_KEY_CHARS + "）";
            }
        }
        return null;
    }

    /** 路径是否合法；合法返回 null，否则返回原因 */
    public static String invalidReason(String path) {
        try {
            parse(path);
            return null;
        } catch (IllegalArgumentException e) {
            return e.getMessage();
        }
    }

    /**
     * 解析路径为段列表：String = 对象 key，Integer = 数组下标。
     * 结构非法抛 IllegalArgumentException（消息即原因）。
     */
    public static List<Object> parse(String path) {
        if (path == null || path.isEmpty()) throw new IllegalArgumentException("路径不能为空");
        if (path.length() > MAX_PATH_LENGTH) throw new IllegalArgumentException("路径长度不能超过 " + MAX_PATH_LENGTH);
        List<Object> segs = new ArrayList<>();
        int i = 0;
        int n = path.length();
        // 首段必须是 key
        boolean expectKey = true;
        while (i < n) {
            if (path.charAt(i) == '[') {
                if (expectKey) throw new IllegalArgumentException("路径必须以变量名开头，不能直接以下标开始");
                int close = path.indexOf(']', i);
                if (close < 0) throw new IllegalArgumentException("数组下标缺少 ']'");
                String digits = path.substring(i + 1, close);
                if (digits.isEmpty()) throw new IllegalArgumentException("数组下标不能为空");
                for (int k = 0; k < digits.length(); k++) {
                    if (digits.charAt(k) < '0' || digits.charAt(k) > '9') {
                        throw new IllegalArgumentException("数组下标必须是数字：" + digits);
                    }
                }
                if (digits.length() > 1 && digits.charAt(0) == '0') {
                    throw new IllegalArgumentException("数组下标不能有前导零：" + digits);
                }
                if (digits.length() > 6) throw new IllegalArgumentException("数组下标过大：" + digits);
                segs.add(Integer.parseInt(digits));
                i = close + 1;
                expectKey = false;
                if (i < n) {
                    char c = path.charAt(i);
                    if (c != '.' && c != '[') throw new IllegalArgumentException("数组下标后只能是 '.' 或 '['");
                }
                continue;
            }
            if (path.charAt(i) == '.') {
                if (expectKey) throw new IllegalArgumentException("路径中出现空段（'.' 后缺少变量名）");
                i++;
                expectKey = true;
                continue;
            }
            int start = i;
            while (i < n && path.charAt(i) != '.' && path.charAt(i) != '[') i++;
            String key = path.substring(start, i);
            String reason = keyInvalidReason(key);
            if (reason != null) throw new IllegalArgumentException(reason);
            segs.add(key);
            expectKey = false;
            if (i < n && path.charAt(i) == '[') continue;
            if (i < n && path.charAt(i) == '.') {
                i++;
                expectKey = true;
            }
        }
        if (expectKey) throw new IllegalArgumentException("路径不能以 '.' 结尾");
        return segs;
    }

    // ── 求值 ──

    /**
     * 按路径取值：命中叶子返回字符串值；路径非法返回 null 并由 {@link #invalidReason} 给出原因。
     * 用于排障与单测，正式解析走扁平表。
     */
    public static String valueAt(Object root, String path) {
        List<Object> segs = parse(path);
        Object cur = root;
        for (Object seg : segs) {
            if (seg instanceof String) {
                if (!(cur instanceof Map)) return null;
                cur = ((Map<?, ?>) cur).get(seg);
            } else {
                if (!(cur instanceof List)) return null;
                List<?> list = (List<?>) cur;
                int idx = (Integer) seg;
                if (idx >= list.size()) return null;
                cur = list.get(idx);
            }
            if (cur == null) return null;
        }
        if (cur instanceof Map || cur instanceof List) return null;
        return String.valueOf(cur);
    }

    // ── 归一化 / 扁平化 / 校验 ──

    /**
     * 归一化：把所有标量叶子转成字符串（`null` → `"null"`），空对象 / 空数组保持原结构。
     * 变量值一律按文本保存，避免 number / boolean / null 在不同入口（表格导入、JSON 导入、JSON 视图）表现不一致。
     * 返回新结构，不修改入参。
     */
    public static Object normalize(Object json) {
        if (json instanceof Map) {
            Map<String, Object> out = new LinkedHashMap<>();
            for (Map.Entry<?, ?> e : ((Map<?, ?>) json).entrySet()) {
                out.put(String.valueOf(e.getKey()), normalize(e.getValue()));
            }
            return out;
        }
        if (json instanceof List) {
            List<Object> out = new ArrayList<>();
            for (Object v : (List<?>) json) out.add(normalize(v));
            return out;
        }
        if (json == null) return "null";
        return String.valueOf(json);
    }

    /**
     * 嵌套对象 → 扁平路径表（path → 叶子字符串）。空对象 / 空数组 / null 不产生条目。
     * 顺序与 JSON 书写顺序一致，便于排障。
     */
    public static Map<String, String> flatten(Object json) {
        Map<String, String> out = new LinkedHashMap<>();
        if (!(json instanceof Map)) return out;
        flattenInto("", (Map<?, ?>) json, out);
        return out;
    }

    private static void flattenInto(String prefix, Map<?, ?> map, Map<String, String> out) {
        for (Map.Entry<?, ?> e : map.entrySet()) {
            String key = String.valueOf(e.getKey());
            String path = prefix.isEmpty() ? key : prefix + "." + key;
            Object v = e.getValue();
            if (v instanceof Map) {
                flattenInto(path, (Map<?, ?>) v, out);
            } else if (v instanceof List) {
                flattenList(path, (List<?>) v, out);
            } else if (v != null) {
                out.put(path, String.valueOf(v));
            }
        }
    }

    private static void flattenList(String prefix, List<?> list, Map<String, String> out) {
        for (int i = 0; i < list.size(); i++) {
            String path = prefix + "[" + i + "]";
            Object v = list.get(i);
            if (v instanceof Map) {
                flattenInto(path, (Map<?, ?>) v, out);
            } else if (v instanceof List) {
                flattenList(path, (List<?>) v, out);
            } else if (v != null) {
                out.put(path, String.valueOf(v));
            }
        }
    }

    /** 结构校验：顶层对象、key 字符集、深度 / 叶子数 / 数组长度 / 值长度上限；不合法抛 IllegalArgumentException */
    public static void validate(Object json) {
        if (!(json instanceof Map)) {
            throw new IllegalArgumentException("环境变量必须是 JSON 对象（顶层不能是数组或标量）");
        }
        Counter counter = new Counter();
        validateMap((Map<?, ?>) json, 1, counter);
    }

    private static final class Counter {
        int leaves;
    }

    private static void validateMap(Map<?, ?> map, int depth, Counter counter) {
        if (depth > MAX_DEPTH) {
            throw new IllegalArgumentException("变量嵌套层级不能超过 " + MAX_DEPTH);
        }
        for (Map.Entry<?, ?> e : map.entrySet()) {
            String key = String.valueOf(e.getKey());
            String reason = keyInvalidReason(key);
            if (reason != null) throw new IllegalArgumentException(reason);
            validateNode(e.getValue(), depth + 1, counter, key);
        }
    }

    private static void validateList(List<?> list, int depth, Counter counter, String path) {
        if (depth > MAX_DEPTH) {
            throw new IllegalArgumentException("变量嵌套层级不能超过 " + MAX_DEPTH + "：" + path);
        }
        if (list.size() > MAX_ARRAY_LENGTH) {
            throw new IllegalArgumentException("数组长度不能超过 " + MAX_ARRAY_LENGTH + "：" + path);
        }
        for (int i = 0; i < list.size(); i++) {
            validateNode(list.get(i), depth + 1, counter, path + "[" + i + "]");
        }
    }

    private static void validateNode(Object v, int depth, Counter counter, String path) {
        if (v instanceof Map) {
            validateMap((Map<?, ?>) v, depth, counter);
            return;
        }
        if (v instanceof List) {
            validateList((List<?>) v, depth, counter, path);
            return;
        }
        counter.leaves++;
        if (counter.leaves > MAX_LEAVES) {
            throw new IllegalArgumentException("变量叶子节点数量不能超过 " + MAX_LEAVES);
        }
        if (v != null && String.valueOf(v).length() > MAX_VALUE_LENGTH) {
            throw new IllegalArgumentException("变量 " + path + " 的值长度不能超过 " + MAX_VALUE_LENGTH);
        }
    }

    // ── 数组折叠与模式匹配（AI 参数化用） ──

    /** 路径的数组下标泛化为 [*]：贷款[1].姓名 → 贷款[*].姓名 */
    public static String patternOf(String path) {
        return path.replaceAll("\\[\\d+]", "[*]");
    }

    /** 扁平表 → 模式集合（去重，保持顺序） */
    public static List<String> patternsOf(Map<String, String> flat) {
        List<String> out = new ArrayList<>();
        for (String path : flat.keySet()) {
            String p = patternOf(path);
            if (!out.contains(p)) out.add(p);
        }
        return out;
    }

    /** 路径是否命中任一 [*] 模式 */
    public static boolean matchesPattern(String path, List<String> patterns) {
        String p = patternOf(path);
        return patterns.contains(p);
    }

    /**
     * 数组折叠：只保留每个数组中下标为 0 的分支（用于发给 AI 的变量清单，数组同构不重复喂）。
     * 例如 贷款[0].x / 贷款[1].x → 只保留 贷款[0].x；贷款[0].明细[1].y 被丢弃。
     */
    public static Map<String, String> foldArrays(Map<String, String> flat) {
        Map<String, String> out = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : flat.entrySet()) {
            if (!hasNonZeroIndex(e.getKey())) out.put(e.getKey(), e.getValue());
        }
        return out;
    }

    /** 路径中是否含非 0 的数组下标 */
    private static boolean hasNonZeroIndex(String path) {
        int i = 0;
        while (i < path.length()) {
            int open = path.indexOf('[', i);
            if (open < 0) return false;
            int close = path.indexOf(']', open);
            if (close < 0) return false;
            if (!"0".equals(path.substring(open + 1, close))) return true;
            i = close + 1;
        }
        return false;
    }
}
