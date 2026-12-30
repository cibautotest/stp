package com.smarttesting.platform.util;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smarttesting.platform.model.StepPayload;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 统一步骤列表（test_cases.steps JSON）工具：类型注册表、派生 NLP、opType 映射、变量扫描、缓存默认。
 *
 * <p>steps 为唯一真相源，nlp 由 {@link #deriveNlp(String)} 派生（每步一行）。类型短名与前端
 * utils/steps.ts、执行引擎 opType 分发器保持一致。select/datePicker/check 为结构化意图类型，
 * Midscene 1.12.2 无专用方法，编译为 aiAct。提取类与 datePicker 默认 cacheable=false。
 */
public final class Steps {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final TypeReference<List<Map<String, Object>>> LIST_TYPE =
            new TypeReference<List<Map<String, Object>>>() { };

    /** 提取类（带 output、默认不缓存） */
    private static final Set<String> EXTRACT_TYPES = Set.of("query", "boolean", "number", "string", "ask", "locate");

    private Steps() {
    }

    public static boolean isExtractType(String type) {
        return type != null && EXTRACT_TYPES.contains(type);
    }

    /** 缓存默认：提取类与 datePicker（动态）默认 false，其余 true */
    public static boolean defaultCacheable(String type) {
        return !(isExtractType(type) || "datePicker".equals(type));
    }

    /** 类型短名 → Midscene opType。未知类型回退 aiAct。 */
    public static String opTypeOf(String type) {
        if (type == null) return "aiAct";
        switch (type) {
            case "gotoUrl": return "gotoUrl";
            case "reload": return "reload";
            case "goBack": return "goBack";
            case "goForward": return "goForward";
            case "tap": return "aiTap";
            case "input": return "aiInput";
            case "hover": return "aiHover";
            case "rightClick": return "aiRightClick";
            case "doubleClick": return "aiDoubleClick";
            case "clearInput": return "aiClearInput";
            case "scroll": return "aiScroll";
            case "keyboardPress": return "aiKeyboardPress";
            case "assert": return "aiAssert";
            case "waitFor": return "aiWaitFor";
            case "sleep": return "sleep";
            case "query": return "aiQuery";
            case "boolean": return "aiBoolean";
            case "number": return "aiNumber";
            case "string": return "aiString";
            case "ask": return "aiAsk";
            case "locate": return "aiLocate";
            case "uploadFile": return "uploadFile";
            case "downloadFile": return "downloadFile";
            case "assertFile": return "assertFile";
            case "javascript": return "javascript";
            case "recordToReport": return "recordToReport";
            // act / select / datePicker / check 及未知类型 → aiAct（意图驱动）
            default: return "aiAct";
        }
    }

    /** 解析 steps JSON 为步骤对象列表；空/非法返回空列表（不抛异常，兼容存量）。 */
    public static List<Map<String, Object>> parse(String stepsJson) {
        if (stepsJson == null || stepsJson.isBlank()) return new ArrayList<>();
        try {
            List<Map<String, Object>> list = MAPPER.readValue(stepsJson, LIST_TYPE);
            return list == null ? new ArrayList<>() : list;
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    public static boolean hasSteps(String stepsJson) {
        return !parse(stepsJson).isEmpty();
    }

    /** 步骤列表序列化为 JSON 字符串（落库/下发）。 */
    public static String toJson(List<Map<String, Object>> steps) {
        try {
            return MAPPER.writeValueAsString(steps == null ? new ArrayList<>() : steps);
        } catch (Exception e) {
            return "[]";
        }
    }

    /**
     * 存量 NLP 机械迁移：每非空行 → 一个 act 步（opType=aiAct、intent=原行文本，缓存键不变、近乎无损）。
     * 动态标签 [动态]/【动态】 行 cacheable=false。返回步骤列表（不落库，由调用方写回）。
     */
    public static List<Map<String, Object>> migrateFromNlp(String nlp) {
        List<Map<String, Object>> steps = new ArrayList<>();
        if (nlp == null || nlp.isBlank()) return steps;
        int idx = 0;
        for (String raw : nlp.split("\\r?\\n")) {
            String line = raw.trim();
            if (line.isEmpty()) continue;
            boolean dynamic = line.contains("[动态]") || line.contains("【动态】");
            String text = line.replace("[动态]", "").replace("【动态】", "").trim();
            Map<String, Object> params = new java.util.LinkedHashMap<>();
            params.put("text", text);
            Map<String, Object> step = new java.util.LinkedHashMap<>();
            step.put("id", "m" + (idx++));
            step.put("type", "act");
            step.put("name", text);
            step.put("params", params);
            step.put("cacheable", !dynamic);
            steps.add(step);
        }
        return steps;
    }

    /** 由步骤列表派生 NLP（每步 descOf 一行，过滤空行）。无 steps 返回 null。 */
    public static String deriveNlp(String stepsJson) {
        List<Map<String, Object>> steps = parse(stepsJson);
        if (steps.isEmpty()) return null;
        List<String> lines = new ArrayList<>();
        for (Map<String, Object> step : steps) {
            String line = descOf(step);
            if (line != null && !line.isBlank()) lines.add(line.trim());
        }
        return lines.isEmpty() ? null : String.join("\n", lines);
    }

    /** 映射为下发载荷列表（opType + intent + params + cacheable + output）。 */
    public static List<StepPayload> toPayloads(String stepsJson) {
        List<StepPayload> payloads = new ArrayList<>();
        for (Map<String, Object> step : parse(stepsJson)) {
            String type = str(step.get("type"));
            if (type == null || type.isBlank()) type = "act";
            Map<String, Object> params = paramsOf(step);
            StepPayload p = new StepPayload();
            p.setId(str(step.get("id")));
            p.setType(type);
            p.setName(str(step.get("name")));
            p.setOpType(opTypeOf(type));
            p.setIntent(descOf(step));
            p.setParams(params);
            Object cacheable = step.get("cacheable");
            p.setCacheable(cacheable instanceof Boolean ? (Boolean) cacheable : defaultCacheable(type));
            p.setOutput(str(params.get("output")));
            payloads.add(p);
        }
        return payloads;
    }

    /** 扫描 steps 中所有 ${路径} 引用（递归 params，跳过 $${...} 转义），去重保持顺序。 */
    public static Set<String> variableNames(String stepsJson) {
        Set<String> names = new LinkedHashSet<>();
        for (Map<String, Object> step : parse(stepsJson)) {
            scanPlaceholders(step.get("params"), names);
        }
        return names;
    }

    private static void scanPlaceholders(Object node, Set<String> names) {
        if (node instanceof String) {
            names.addAll(PlaceholderScanner.names((String) node));
        } else if (node instanceof Map) {
            for (Object v : ((Map<?, ?>) node).values()) scanPlaceholders(v, names);
        } else if (node instanceof List) {
            for (Object v : (List<?>) node) scanPlaceholders(v, names);
        }
    }

    /** 递归收集 steps（含 group 子步）中 ref 步引用的资产 ID（去重保持顺序）。 */
    public static Set<String> referencedAssetIds(String stepsJson) {
        Set<String> ids = new LinkedHashSet<>();
        collectRefs(parse(stepsJson), ids);
        return ids;
    }

    private static void collectRefs(List<Map<String, Object>> steps, Set<String> ids) {
        for (Map<String, Object> step : steps) {
            String type = str(step.get("type"));
            if ("ref".equals(type)) {
                String assetId = p(paramsOf(step), "assetId");
                if (!assetId.isEmpty()) ids.add(assetId);
            } else if ("group".equals(type)) {
                collectRefs(childSteps(step), ids);
            }
        }
    }

    /** 提取 steps 中引用指定资产的 ref 步实参绑定列表（签名变更校验用）。 */
    public static List<Map<String, Object>> refBindingsForAsset(String stepsJson, String assetId) {
        List<Map<String, Object>> result = new ArrayList<>();
        collectBindings(parse(stepsJson), assetId, result);
        return result;
    }

    @SuppressWarnings("unchecked")
    private static void collectBindings(List<Map<String, Object>> steps, String assetId, List<Map<String, Object>> result) {
        for (Map<String, Object> step : steps) {
            String type = str(step.get("type"));
            if ("ref".equals(type)) {
                Map<String, Object> params = paramsOf(step);
                if (assetId.equals(p(params, "assetId"))) {
                    Object b = params.get("bindings");
                    result.add(b instanceof Map ? (Map<String, Object>) b : new java.util.LinkedHashMap<>());
                }
            } else if ("group".equals(type)) {
                collectBindings(childSteps(step), assetId, result);
            }
        }
    }

    /** group 步的子步骤列表（step.steps）。 */
    @SuppressWarnings("unchecked")
    public static List<Map<String, Object>> childSteps(Map<String, Object> groupStep) {
        Object s = groupStep.get("steps");
        if (s instanceof List) return (List<Map<String, Object>>) s;
        return new ArrayList<>();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> paramsOf(Map<String, Object> step) {
        Object p = step.get("params");
        if (p instanceof Map) return (Map<String, Object>) p;
        return new java.util.LinkedHashMap<>();
    }

    private static String str(Object o) {
        return o == null ? null : String.valueOf(o);
    }

    private static String p(Map<String, Object> params, String key) {
        String v = str(params.get(key));
        return v == null ? "" : v;
    }

    /** 单步派生 NLP 行（与前端 descOf / 原型 nlp 模板一致）。 */
    public static String descOf(Map<String, Object> step) {
        String type = str(step.get("type"));
        if (type == null) type = "act";
        Map<String, Object> params = paramsOf(step);
        switch (type) {
            case "gotoUrl": return "打开 " + p(params, "url");
            case "reload": return "刷新当前页面";
            case "goBack": return "浏览器后退一页";
            case "goForward": return "浏览器前进一页";
            case "tap": return "点击" + p(params, "locate");
            case "input": return "在" + p(params, "locate")
                    + ("append".equals(p(params, "mode")) ? "追加输入" : "输入") + " " + p(params, "value");
            case "hover": return "悬停在" + p(params, "locate");
            case "rightClick": return "右键点击" + p(params, "locate");
            case "doubleClick": return "双击" + p(params, "locate");
            case "clearInput": return "清空" + p(params, "locate");
            case "scroll": {
                String dir = p(params, "direction");
                String dirCn = "up".equals(dir) ? "上" : "left".equals(dir) ? "左" : "right".equals(dir) ? "右" : "下";
                String dist = p(params, "distance");
                String area = p(params, "locate");
                return "在" + (area.isEmpty() ? "页面" : area) + "向" + dirCn + "滚动 " + (dist.isEmpty() ? "500" : dist) + "px";
            }
            case "keyboardPress": return "按下 " + p(params, "key") + " 键";
            case "select": return "在" + p(params, "locate") + "下拉中选择「" + p(params, "option") + "」";
            case "datePicker": return "在" + p(params, "locate") + "选择日期 " + p(params, "date");
            case "check": {
                String state = p(params, "state");
                String verb = "uncheck".equals(state) ? "取消勾选" : "toggle".equals(state) ? "切换" : "勾选";
                return verb + p(params, "locate");
            }
            case "assert": return "断言：" + p(params, "assertion");
            case "waitFor": {
                String timeout = p(params, "timeout");
                return "等待「" + p(params, "condition") + "」（超时 " + (timeout.isEmpty() ? "15000" : timeout) + "ms）";
            }
            case "sleep": {
                String ms = p(params, "ms");
                return "固定等待 " + (ms.isEmpty() ? "0" : ms) + "ms";
            }
            case "query": return "提取：" + p(params, "demand") + " → ${" + outVar(params) + "}";
            case "boolean": return "判断：" + p(params, "prompt") + " → ${" + outVar(params) + "}";
            case "number": return "提取数字：" + p(params, "prompt") + " → ${" + outVar(params) + "}";
            case "string": return "提取文本：" + p(params, "prompt") + " → ${" + outVar(params) + "}";
            case "ask": return "问答：" + p(params, "question") + " → ${" + outVar(params) + "}";
            case "uploadFile": return "上传文件 " + p(params, "filePath") + " 到" + orDefault(p(params, "target"), "上传控件");
            case "downloadFile": return "下载文件：点击" + p(params, "target");
            case "assertFile": return "断言文件 " + p(params, "fileName") + " 内容满足：" + p(params, "expectation");
            case "javascript": return "执行 JS 脚本";
            case "recordToReport": return "记录截图：" + p(params, "title");
            case "locate": {
                String out = p(params, "output");
                return "定位元素：" + p(params, "locate") + (out.isEmpty() ? "" : " → ${" + out + "}");
            }
            case "act":
            default:
                return p(params, "text");
        }
    }

    private static String outVar(Map<String, Object> params) {
        String out = p(params, "output");
        return out.isEmpty() ? "runtime.?" : out;
    }

    private static String orDefault(String v, String def) {
        return v == null || v.isEmpty() ? def : v;
    }
}