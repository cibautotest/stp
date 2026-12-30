package com.smarttesting.platform.service;

import com.smarttesting.platform.entity.StepGroup;
import com.smarttesting.platform.util.Steps;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 步骤编译期展开器：把含 group（本地嵌套）/ ref（资产活引用）的步骤列表递归内联展开为平铺步骤。
 *
 * <p>语义（定稿方案分支3）：
 * <ul>
 *   <li>group：内联子步，id 命名空间 childId@groupId，来源 source:{group:名称}；</li>
 *   <li>ref：加载资产最新版步骤，形参 ${arg.P} 用实参绑定替换（实参可为字面量或 ${case.*}/${env.*}），
 *       内联展开，来源 source:{asset:名称, version}；</li>
 *   <li>允许嵌套 ref，保存/展开时环检测（资产 ID 链）+ 深度上限 5 层；</li>
 *   <li>展开后平铺步骤交引擎 opType 分发；缓存靠内容失配自然失效。</li>
 * </ul>
 */
@Service
public class StepExpander {

    public static final int MAX_DEPTH = 5;
    private static final Pattern ARG_PATTERN = Pattern.compile("\\$\\{arg\\.([^}]+)\\}");

    @Resource private StepGroupService stepGroupService;

    /** 展开 steps JSON 为平铺步骤列表（无 group/ref）。无 group/ref 时原样返回。 */
    public List<Map<String, Object>> expand(String stepsJson) {
        return expandSteps(Steps.parse(stepsJson), new HashSet<>(), 0, null);
    }

    /** 展开后重新序列化为 JSON（供哈希/下发）。 */
    public String expandToJson(String stepsJson) {
        List<Map<String, Object>> flat = expand(stepsJson);
        try {
            return new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(flat);
        } catch (Exception e) {
            return stepsJson;
        }
    }

    private List<Map<String, Object>> expandSteps(List<Map<String, Object>> steps, Set<String> assetChain,
                                                  int depth, Map<String, Object> source) {
        if (depth > MAX_DEPTH) {
            throw new IllegalArgumentException("步骤展开超过最大深度 " + MAX_DEPTH + " 层（可能存在过深嵌套）");
        }
        List<Map<String, Object>> result = new ArrayList<>();
        for (Map<String, Object> step : steps) {
            String type = str(step.get("type"));
            String stepId = str(step.get("id"));
            if ("group".equals(type)) {
                Map<String, Object> groupSource = new LinkedHashMap<>();
                groupSource.put("group", str(step.get("name")));
                List<Map<String, Object>> children = Steps.childSteps(step);
                for (Map<String, Object> child : expandSteps(children, assetChain, depth + 1, groupSource)) {
                    child.put("id", str(child.get("id")) + "@" + stepId);
                    result.add(child);
                }
            } else if ("ref".equals(type)) {
                Map<String, Object> params = paramsOf(step);
                String assetId = str(params.get("assetId"));
                if (assetId == null || assetId.isEmpty()) {
                    throw new IllegalArgumentException("ref 步缺少 assetId");
                }
                if (assetChain.contains(assetId)) {
                    throw new IllegalArgumentException("步骤资产循环引用: " + assetId);
                }
                StepGroup asset = stepGroupService.getById(assetId);
                if (asset == null) {
                    throw new IllegalArgumentException("引用的步骤组资产不存在: " + assetId);
                }
                Map<String, Object> bindings = bindingsOf(params);
                List<Map<String, Object>> assetSteps = Steps.parse(asset.getSteps());
                List<Map<String, Object>> substituted = substituteArgs(assetSteps, bindings);
                Map<String, Object> assetSource = new LinkedHashMap<>();
                assetSource.put("asset", asset.getName());
                assetSource.put("version", asset.getVersion());
                assetChain.add(assetId);
                List<Map<String, Object>> expanded = expandSteps(substituted, assetChain, depth + 1, assetSource);
                assetChain.remove(assetId);
                // 出参绑定：按 asset.outputs + ref.outBindings 把资产提取步 output 重写为调用方 runtime 变量
                applyOutBindings(expanded, asset.getOutputs(), outBindingsOf(params));
                for (Map<String, Object> child : expanded) {
                    child.put("id", str(child.get("id")) + "@" + stepId);
                    result.add(child);
                }
            } else {
                Map<String, Object> flat = new LinkedHashMap<>(step);
                if (source != null) flat.put("source", source);
                result.add(flat);
            }
        }
        return result;
    }

    /** 把资产步骤中的形参 ${arg.P} 替换为实参绑定值（递归 params/intent/description/name）。未绑定的保留原样。 */
    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> substituteArgs(List<Map<String, Object>> steps, Map<String, Object> bindings) {
        List<Map<String, Object>> result = new ArrayList<>();
        for (Map<String, Object> step : steps) {
            Map<String, Object> copy = new LinkedHashMap<>(step);
            for (Map.Entry<String, Object> entry : copy.entrySet()) {
                entry.setValue(substituteNode(entry.getValue(), bindings));
            }
            result.add(copy);
        }
        return result;
    }

    private Object substituteNode(Object node, Map<String, Object> bindings) {
        if (node instanceof String) {
            return substituteString((String) node, bindings);
        } else if (node instanceof Map) {
            Map<String, Object> out = new LinkedHashMap<>();
            for (Map.Entry<?, ?> e : ((Map<?, ?>) node).entrySet()) {
                out.put(String.valueOf(e.getKey()), substituteNode(e.getValue(), bindings));
            }
            return out;
        } else if (node instanceof List) {
            List<Object> out = new ArrayList<>();
            for (Object v : (List<?>) node) out.add(substituteNode(v, bindings));
            return out;
        }
        return node;
    }

    private String substituteString(String text, Map<String, Object> bindings) {
        Matcher m = ARG_PATTERN.matcher(text);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String key = m.group(1);
            Object val = bindings.get(key);
            String replacement = val == null ? m.group(0) : String.valueOf(val);
            m.appendReplacement(sb, Matcher.quoteReplacement(replacement));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> paramsOf(Map<String, Object> step) {
        Object p = step.get("params");
        if (p instanceof Map) return (Map<String, Object>) p;
        return new LinkedHashMap<>();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> bindingsOf(Map<String, Object> params) {
        Object b = params.get("bindings");
        if (b instanceof Map) return (Map<String, Object>) b;
        return new LinkedHashMap<>();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> outBindingsOf(Map<String, Object> params) {
        Object b = params.get("outBindings");
        if (b instanceof Map) return (Map<String, Object>) b;
        return new LinkedHashMap<>();
    }

    /**
     * 出参绑定重写：asset.outputs [{name,from}] 定义资产内部输出（from=资产内 runtime 变量），
     * ref.outBindings {name: 调用方runtime变量} 把资产输出映射到调用方。把展开后提取步的 output（==from）重写为调用方变量，
     * 引擎执行该提取步时直接写调用方 runtime 作用域。
     */
    private static void applyOutBindings(List<Map<String, Object>> expanded, String outputsJson, Map<String, Object> outBindings) {
        if (outBindings.isEmpty() || outputsJson == null || outputsJson.isBlank()) return;
        List<Map<String, Object>> outputs;
        try {
            outputs = new com.fasterxml.jackson.databind.ObjectMapper().readValue(
                    outputsJson, new com.fasterxml.jackson.core.type.TypeReference<List<Map<String, Object>>>() { });
        } catch (Exception e) {
            return;
        }
        for (Map<String, Object> out : outputs) {
            String name = str(out.get("name"));
            String from = str(out.get("from"));
            String callerVar = str(outBindings.get(name));
            if (from.isEmpty() || callerVar.isEmpty()) continue;
            for (Map<String, Object> step : expanded) {
                if (from.equals(str(step.get("output")))) {
                    step.put("output", callerVar);
                }
            }
        }
    }

    private static String str(Object o) {
        return o == null ? "" : String.valueOf(o);
    }
}