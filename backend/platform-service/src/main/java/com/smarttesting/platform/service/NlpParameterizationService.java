package com.smarttesting.platform.service;

import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.smarttesting.platform.entity.Environment;
import com.smarttesting.platform.model.ParameterizeSelection;
import com.smarttesting.platform.util.CaseVariables;
import com.smarttesting.platform.util.PlaceholderScanner;
import com.smarttesting.platform.util.VariablePath;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * NLP 自动参数化（设计见 openspec/changes/nlp-ai-parameterization/design.md）：
 * 1. 本地精确匹配——环境变量值逐字出现在 NLP 中即为候选（保守规则，不依赖 AI）；
 * 2. AI 语义补充——只带变量名/描述，AI 输出"变量 ↔ 原文片段"映射清单，后端校验后代入，全文始终由后端拼接。
 * propose 与 apply 共用 {@link #findOccurrences}，保证出现序号对齐。
 */
@Slf4j
@Service
public class NlpParameterizationService {

    public static final String KIND_EXACT = "exact";
    public static final String KIND_DISAMBIGUATE = "disambiguate";
    public static final String KIND_SEMANTIC = "semantic";

    /** 值 trim 后短于该长度不参与匹配（防短值误伤）：ASCII 值 3 位；含汉字的值（如 2 字姓名）2 位 */
    static final int MIN_VALUE_LENGTH = 3;
    static final int MIN_CJK_VALUE_LENGTH = 2;
    static final int MIN_SEMANTIC_LENGTH = 2;
    static final int MAX_SEMANTIC_LENGTH = 50;

    static final String SYSTEM_PROMPT = "你是一个测试用例参数化助手。用户会给出一段用自然语言描述的测试步骤文本，以及一组环境变量。" +
            "环境变量以\"路径\"命名，路径本身就是数据的业务结构：用 . 表示下一级字段，用 [n] 表示数组的第 n+1 个元素（从 0 开始）。" +
            "例如 贷款[0].主贷人.姓名 表示\"第 1 笔贷款的贷款人姓名\"。部分变量带当前值。\n" +
            "变量路径的第一段是来源：以 env. 开头表示环境变量（如 env.贷款[0].主贷人.姓名、env.baseUrl），以 case. 开头表示用例变量（如 case.订单.编号）。" +
            "输出变量路径时必须原样保留来源前缀，不要省略。\n" +
            "你的任务是把文本中\"写死的数据\"对应到变量路径，输出路径与原文片段的映射。\n" +
            "规则：\n" +
            "1. 只输出 JSON，不要任何解释。格式：{\"mappings\":[{\"variable\":\"变量路径\",\"text\":\"原文片段\",\"also\":[\"其它可能的变量\"]}],\"disambiguate\":[{\"text\":\"原文片段\",\"variable\":\"变量路径\",\"also\":[\"其它可能的变量\"]}],\"newVariables\":[{\"text\":\"原文片段\",\"name\":\"新变量名\",\"reason\":\"建议原因\"}]}\n" +
            "2. mappings 用于语义对应：文本中没有出现变量值、但某个描述性短语明显指代某个变量时（如\"测试环境地址\"→baseUrl、\"管理员账号\"→adminUser、\"主贷人姓名\"→贷款[0].主贷人.姓名），text 必须是原文中逐字连续存在的片段，不要包含动词等无关文字；没有这类对应就返回空数组。" +
            "variable 是可能性最高的变量；如果还有其它说得通的变量，按可能性从高到低放进 also 数组（最多 3 个，没有就不写）。" +
            "注意：输入框/控件的名称或字段标签（如\"账号输入框\"、\"客户姓名框\"、\"输入账号 xxx\"里的\"账号\"）不是数据本身，禁止映射；同一步骤里已经写了具体值的地方，不要再把该步骤的标签映射成变量。\n" +
            "3. 变量清单中的数组只列出了第 1 组元素（下标 0），数组各元素结构相同；若文本指代的是第 2 组数据，请按同样结构输出下标为 1 的路径（如 贷款[1].贷款编号）。\n" +
            "4. disambiguate 用于同值多变量：ambiguous 列表中每段文字对应多个候选变量，请根据上下文与路径语义选出最贴切的一个，其次说得通的按可能性从高到低放进 also；拿不准就不要输出该项。\n" +
            "5. 禁止改写、翻译、补充文本中的任何其它内容；禁止输出与变量清单结构不同的路径。\n" +
            "6. newVariables 用于环境里还没有的取值：文本中写死的、换一个环境或换一条数据时很可能要改的测试数据（如文件路径、证件号、手机号、订单号、金额、账号），而变量清单里没有能对应它的变量时，建议把它做成新变量。" +
            "text 必须是原文中逐字连续存在的片段且不与 mappings、disambiguate 里的片段重叠；name 用小驼峰英文（如 uploadFilePath、mobile），含义明确，不能与变量清单里已有的变量同名，同一段文本只建议一次；reason 用一句话说明为什么适合做成变量。没有这类取值就返回空数组。";

    @Resource
    private ParameterizationAiClient aiClient;

    @Resource
    private EnvironmentService environmentService;

    // ── 结果对象 ──

    @Data
    public static class Occurrence {
        /** 该片段在 NLP 中的第几次出现（0 起，apply 用同一规则定位） */
        private int index;
        /** 所在行号（1 起） */
        private int line;
        /** 所在行原文 */
        private String before;
        /** 所在行替换为 ${variable} 后 */
        private String after;
    }

    @Data
    public static class Item {
        private String id;
        private String variable;
        /** exact / disambiguate / semantic */
        private String kind;
        /** 原文片段 */
        private String text;
        /** 变量当前值 */
        private String value;
        /** disambiguate 时的全部候选变量 */
        private List<String> candidates;
        /** 模型给出的其它可能变量，按可能性从高到低（最多 3 个） */
        private List<String> alternatives;
        /** 当前变量是否由模型选出（false = 规则兜底） */
        private boolean aiDecided;
        /**
         * 同一路径在用例变量与环境变量里都有：必须由用户选择来源，variable 为空、不预选；
         * 未选择时 apply 不替换（openspec/changes/case-variables design D5）
         */
        private boolean requireChoice;
        private List<Occurrence> occurrences = new ArrayList<>();
    }

    /** 按可能性排序后的一个候选变量 */
    @Data
    public static class RankedOption {
        private String variable;
        /** 变量当前值 */
        private String value;
        /** exact（值逐字匹配）/ ai（模型判断）/ rule（规则兜底） */
        private String source;
    }

    /**
     * 把候选项展开成"按可能性从高到低"的候选列表：当前使用的变量排第一；
     * 模型给出的其它可能跟上；同值多变量里剩下的按路径浅 → 字典序。
     */
    public static List<RankedOption> rankOptions(Item item, Map<String, String> vars) {
        List<RankedOption> out = new ArrayList<>();
        if (item == null) return out;
        // 两边都有、等待用户选择：候选按原顺序全部列出
        if (item.isRequireChoice() && item.getCandidates() != null) {
            for (String c : item.getCandidates()) {
                if (c != null) out.add(option(c.trim(), vars, "rule"));
            }
            return out;
        }
        if (item.getVariable() == null) return out;
        String top = item.getVariable().trim();
        boolean exact = KIND_EXACT.equals(item.getKind());
        out.add(option(top, vars, exact ? "exact" : item.isAiDecided() ? "ai" : "rule"));
        Set<String> seen = new LinkedHashSet<>();
        seen.add(top);
        if (!exact && item.getAlternatives() != null) {
            for (String alt : item.getAlternatives()) {
                if (alt != null && seen.add(alt.trim())) out.add(option(alt.trim(), vars, "ai"));
            }
        }
        if (item.getCandidates() != null && item.getCandidates().size() > 1) {
            List<String> rest = new ArrayList<>();
            for (String c : item.getCandidates()) {
                if (c != null && seen.add(c.trim())) rest.add(c.trim());
            }
            rest.sort(Comparator.comparingInt(NlpParameterizationService::depthOf).thenComparing(Comparator.naturalOrder()));
            for (String c : rest) out.add(option(c, vars, "rule"));
        }
        return out;
    }

    private static RankedOption option(String variable, Map<String, String> vars, String source) {
        RankedOption o = new RankedOption();
        o.setVariable(variable);
        o.setValue(vars == null ? null : vars.get(variable));
        o.setSource(source);
        return o;
    }

    @Data
    public static class Proposal {
        private String environmentId;
        private String environmentName;
        /** AI 不可用时的原因（非空表示仅返回了精确匹配） */
        private String aiSkipped;
        private List<Item> items = new ArrayList<>();
        /** 环境里还没有对应变量的取值：模型建议新增的变量（由用户决定是否加入执行环境） */
        private List<NewItem> newVariables = new ArrayList<>();
    }

    /** 新变量建议：原文片段 + 建议的变量名 */
    @Data
    public static class NewItem {
        private String text;
        private String name;
        /** 建议原因（给用户看的一句话） */
        private String reason;
        private List<Occurrence> occurrences = new ArrayList<>();
    }

    @Data
    public static class ApplyResult {
        private String nlp;
        private String yaml;
        private int nlpReplaced;
        private int yamlReplaced;
    }

    /** 候选区间：[start, end) 与命中的变量 */
    private static final class Span {
        final int start;
        final int end;
        final String text;
        final List<String> variables;

        Span(int start, int end, String text, List<String> variables) {
            this.start = start;
            this.end = end;
            this.text = text;
            this.variables = variables;
        }

        int length() { return end - start; }
    }

    // ── 入口 ──

    /**
     * 带来源前缀的变量表（design D5）：用例变量加 {@code case.}，环境变量（含 baseUrl）加 {@code env.}。
     * 用例变量在前，环境变量在后；候选、AI 输出与应用结果里的变量名都带前缀。
     */
    public static Map<String, String> qualifiedVars(Environment env, String caseVariables) {
        Map<String, String> out = new LinkedHashMap<>();
        CaseVariables.variablesOf(caseVariables)
                .forEach((path, value) -> out.put(CaseVariables.qualify(CaseVariables.CASE_PREFIX, path), value));
        EnvironmentService.variablesOf(env)
                .forEach((path, value) -> out.put(CaseVariables.qualify(CaseVariables.ENV_PREFIX, path), value));
        return out;
    }

    /** 变量名所属的来源标签（用例变量 / 环境变量） */
    public static String sourceLabelOf(String variable) {
        CaseVariables.Qualified q = CaseVariables.split(variable);
        if (q == null) return "环境变量";
        return CaseVariables.CASE_PREFIX.equals(q.getSource()) ? "用例变量" : "环境变量";
    }

    /** 按项目 + 环境提案：环境必须属于该项目（否则 IllegalArgumentException → 400） */
    public Proposal proposeFor(String projectId, String environmentId, String nlp) {
        return proposeFor(projectId, environmentId, nlp, null);
    }

    /** 同上，并带上用例变量（页面草稿或已保存的 JSON） */
    public Proposal proposeFor(String projectId, String environmentId, String nlp, String caseVariables) {
        Environment env = environmentService.resolveEffective(projectId, environmentId);
        Proposal p = propose(nlp, qualifiedVars(env, caseVariables));
        if (env != null) {
            p.setEnvironmentId(env.getId());
            p.setEnvironmentName(env.getName());
        }
        return p;
    }

    public Proposal propose(String nlp, Environment env) {
        return propose(nlp, qualifiedVars(env, null));
    }

    /**
     * 仅本地精确匹配（不调模型）：给「AI 优化三栏工作台」做毫秒级候选。
     * 优化后的步骤文本要用同一份实现重新扫描，保证中栏候选与右栏文本对得上。
     */
    public Proposal localPropose(String nlp, Map<String, String> vars) {
        Proposal p = new Proposal();
        if (nlp == null || nlp.isEmpty() || vars == null || vars.isEmpty()) return p;
        p.setItems(new ArrayList<>(localItems(nlp, exactSpans(nlp, vars))));
        return p;
    }

    /** 仅本地精确匹配（环境变量 + 用例变量，变量名带来源前缀） */
    public Proposal localPropose(String nlp, Environment env, String caseVariables) {
        Proposal p = localPropose(nlp, qualifiedVars(env, caseVariables));
        if (env != null) {
            p.setEnvironmentId(env.getId());
            p.setEnvironmentName(env.getName());
        }
        return p;
    }

    /** 流式（环境变量 + 用例变量） */
    public Proposal proposeStreaming(String nlp, Environment env, String caseVariables, Sink sink) {
        Proposal p = proposeStreaming(nlp, qualifiedVars(env, caseVariables), sink);
        if (env != null) {
            p.setEnvironmentId(env.getId());
            p.setEnvironmentName(env.getName());
        }
        return p;
    }

    /** 核心（同步）：本地精确匹配 + AI 语义补充（失败降级） */
    public Proposal propose(String nlp, Map<String, String> vars) {
        Proposal p = new Proposal();
        if (nlp == null || nlp.isEmpty() || vars == null || vars.isEmpty()) return p;
        List<Span> spans = exactSpans(nlp, vars);
        p.setItems(localItems(nlp, spans));
        try {
            applyAi(aiClient.complete(SYSTEM_PROMPT, buildPrompt(nlp, vars, spans).json), nlp, vars, spans, p);
        } catch (RuntimeException e) {
            log.warn("[Parameterize] AI 语义补充不可用，仅返回精确匹配: {}", e.getMessage());
            p.setAiSkipped(e.getMessage());
        }
        return p;
    }

    /**
     * 流式：按阶段把过程推给 sink（事件名 exact / variables / reasoning / ai），返回最终提案（与同步结果一致）。
     * 精确匹配毫秒级先到；AI 失败只影响语义补充（ai 事件带 error），不抛出。
     */
    public Proposal proposeStreaming(String nlp, Map<String, String> vars, Sink sink) {
        long t0 = System.nanoTime();
        Proposal p = new Proposal();
        if (nlp == null || nlp.isEmpty()) return p;
        Map<String, String> v = vars == null ? Map.of() : vars;

        List<Span> spans = exactSpans(nlp, v);
        p.setItems(localItems(nlp, spans));
        StageData exact = new StageData();
        exact.put("items", new ArrayList<>(p.getItems()));
        exact.put("elapsedMs", elapsedMs(t0));
        sink.event("exact", exact);
        if (v.isEmpty()) return p;

        Prompt prompt = buildPrompt(nlp, v, spans);
        StageData variables = new StageData();
        variables.put("variables", prompt.variables);
        variables.put("folded", prompt.folded);
        variables.put("elapsedMs", elapsedMs(t0));
        sink.event("variables", variables);

        long tAi = System.nanoTime();
        StageData ai = new StageData();
        try {
            StringBuilder content = new StringBuilder();
            aiClient.stream(SYSTEM_PROMPT, prompt.json, delta -> {
                StageData ev = new StageData();
                ev.put("delta", delta);
                sink.event("reasoning", ev);
            }, content::append);
            List<Verdict> verdicts = applyAi(content.toString(), nlp, v, spans, p);
            ai.put("verdicts", verdicts);
            ai.put("raw", content.toString());
        } catch (RuntimeException e) {
            log.warn("[Parameterize] AI 语义补充不可用，仅返回精确匹配: {}", e.getMessage());
            p.setAiSkipped(e.getMessage());
            ai.put("error", e.getMessage());
        }
        ai.put("elapsedMs", elapsedMs(tAi));
        sink.event("ai", ai);
        return p;
    }

    /** 阶段事件负载（直接序列化为 JSON） */
    public static class StageData extends LinkedHashMap<String, Object> {
    }

    /** 事件接收方（Controller 用 SseEmitter 实现；单测用列表） */
    public interface Sink {
        void event(String name, Object data);
    }

    /** 发给 AI 的变量信息（值是否附带对用户可见） */
    @Data
    public static class VariableInfo {
        /** 变量路径（如 贷款[0].主贷人.姓名） */
        private String name;
        private boolean valueIncluded;
    }

    /** AI 一条映射的校验结论 */
    @Data
    public static class Verdict {
        /** mapping（语义映射）/ disambiguate（同值选变量） */
        private String type;
        private String variable;
        private String text;
        private boolean accepted;
        /** 丢弃原因（采纳时为 null） */
        private String reason;
    }

    private static final class Prompt {
        final String json;
        final List<VariableInfo> variables;
        /** 是否对数组做了折叠（变量条数因数组同构而减少） */
        final boolean folded;

        Prompt(String json, List<VariableInfo> variables, boolean folded) {
            this.json = json;
            this.variables = variables;
            this.folded = folded;
        }
    }

    private static long elapsedMs(long sinceNanos) {
        return (System.nanoTime() - sinceNanos) / 1_000_000L;
    }

    /** 精确匹配区间 → 候选项（同文案聚合；同值多变量先用确定性兜底） */
    private static List<Item> localItems(String nlp, List<Span> spans) {
        Map<String, Item> items = new LinkedHashMap<>();
        for (Span s : spans) {
            Item item = items.get(s.text);
            if (item == null) {
                item = new Item();
                item.setId(s.variables.size() > 1 ? s.variables.get(0) + "|" + s.text : s.variables.get(0));
                item.setText(s.text);
                item.setValue(s.text);
                // 同一路径在用例变量与环境变量里都有：不替用户选，variable 留空、候选都列出
                boolean both = hasCrossSourceDuplicate(s.variables);
                item.setKind(both || s.variables.size() > 1 ? KIND_DISAMBIGUATE : KIND_EXACT);
                item.setCandidates(s.variables.size() > 1 ? new ArrayList<>(s.variables) : null);
                if (both) {
                    item.setRequireChoice(true);
                    item.setVariable(null);
                    item.setId("choice|" + s.text);
                } else {
                    item.setVariable(chooseFallback(s.variables));
                    item.setId(s.variables.size() > 1 ? s.variables.get(0) + "|" + s.text : s.variables.get(0));
                }
                items.put(s.text, item);
            }
            String previewVar = item.getVariable() != null ? item.getVariable() : s.variables.get(0);
            item.getOccurrences().add(occurrence(nlp, s.start, s.end, indexOf(nlp, s.text, true, s.start), previewVar));
        }
        return new ArrayList<>(items.values());
    }

    /**
     * 纯函数：按勾选的映射替换。NLP 只替换 selections 指定序号的出现处；YAML 替换同一片段的全部出现处。
     */
    public ApplyResult apply(String nlp, String yaml, List<ParameterizeSelection> selections) {
        ApplyResult r = new ApplyResult();
        r.setNlp(nlp);
        r.setYaml(yaml);
        if (nlp == null || selections == null || selections.isEmpty()) return r;

        List<Span> nlpRepl = new ArrayList<>();
        List<Span> yamlRepl = new ArrayList<>();
        for (ParameterizeSelection sel : selections) {
            if (sel == null || sel.getVariable() == null || sel.getText() == null || sel.getText().isBlank()) continue;
            boolean boundary = !KIND_SEMANTIC.equals(sel.getKind());
            String text = sel.getText().trim();
            String variable = sel.getVariable().trim();
            List<int[]> occ = findOccurrences(nlp, text, boundary);
            if (sel.getOccurrences() != null) {
                for (Integer i : sel.getOccurrences()) {
                    if (i != null && i >= 0 && i < occ.size()) {
                        nlpRepl.add(new Span(occ.get(i)[0], occ.get(i)[1], text, List.of(variable)));
                    }
                }
            }
            if (yaml != null && !yaml.isEmpty()) {
                for (int[] o : findOccurrences(yaml, text, boundary)) {
                    yamlRepl.add(new Span(o[0], o[1], text, List.of(variable)));
                }
            }
        }
        if (!nlpRepl.isEmpty()) {
            StringBuilder sb = new StringBuilder(nlp.length() + 64);
            r.setNlpReplaced(replaceInto(nlp, nlpRepl, sb));
            r.setNlp(sb.toString());
        }
        if (yaml != null && !yaml.isEmpty() && !yamlRepl.isEmpty()) {
            StringBuilder sb = new StringBuilder(yaml.length() + 64);
            r.setYamlReplaced(replaceInto(yaml, yamlRepl, sb));
            r.setYaml(sb.toString());
        }
        return r;
    }

    // ── 查找（propose 与 apply 共用） ──

    /**
     * needle 在 text 中的非重叠出现处 [start, end)，排除已有占位符 / 转义 token 区间。
     * boundary = true 时套用字母数字边界规则（精确匹配）；false 为逐字出现即算（semantic）。
     */
    public static List<int[]> findOccurrences(String text, String needle, boolean boundary) {
        List<int[]> out = new ArrayList<>();
        if (text == null || text.isEmpty() || needle == null || needle.isEmpty() || needle.length() > text.length()) return out;
        List<int[]> protectedRanges = protectedRanges(text);
        boolean headWord = isWord(needle.charAt(0));
        boolean tailWord = isWord(needle.charAt(needle.length() - 1));
        int from = 0;
        while (from <= text.length() - needle.length()) {
            int at = text.indexOf(needle, from);
            if (at < 0) break;
            int end = at + needle.length();
            from = end;
            if (boundary && headWord && at > 0 && isWord(text.charAt(at - 1))) continue;
            if (boundary && tailWord && end < text.length() && isWord(text.charAt(end))) continue;
            if (overlapsAny(at, end, protectedRanges)) continue;
            out.add(new int[]{at, end});
        }
        return out;
    }

    private static boolean isWord(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '_';
    }

    /** 最短参与长度：含汉字的值 2 位（如姓名），其余 3 位 */
    static int minLengthFor(String value) {
        for (int i = 0; i < value.length(); i++) {
            if (Character.UnicodeScript.of(value.charAt(i)) == Character.UnicodeScript.HAN) return MIN_CJK_VALUE_LENGTH;
        }
        return MIN_VALUE_LENGTH;
    }

    /** 占位符 / 转义 token 的区间（这些区域不参与匹配） */
    private static List<int[]> protectedRanges(String text) {
        List<int[]> ranges = new ArrayList<>();
        int pos = 0;
        for (PlaceholderScanner.Token t : PlaceholderScanner.tokenize(text)) {
            int len = t.getText().length();
            if (t.getType() != PlaceholderScanner.TokenType.TEXT) ranges.add(new int[]{pos, pos + len});
            pos += len;
        }
        return ranges;
    }

    private static boolean overlapsAny(int start, int end, List<int[]> ranges) {
        for (int[] r : ranges) {
            if (start < r[1] && r[0] < end) return true;
        }
        return false;
    }

    /** 精确匹配区间：按区间聚合变量名，重叠取左最长 */
    private static List<Span> exactSpans(String nlp, Map<String, String> vars) {
        Map<String, List<String>> byRange = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : vars.entrySet()) {
            String value = e.getValue() == null ? "" : e.getValue().trim();
            if (e.getKey() == null || value.length() < minLengthFor(value)) continue;
            for (int[] o : findOccurrences(nlp, value, true)) {
                byRange.computeIfAbsent(o[0] + ":" + o[1], k -> new ArrayList<>()).add(e.getKey());
            }
        }
        List<Span> all = new ArrayList<>();
        for (Map.Entry<String, List<String>> e : byRange.entrySet()) {
            int colon = e.getKey().indexOf(':');
            int start = Integer.parseInt(e.getKey().substring(0, colon));
            int end = Integer.parseInt(e.getKey().substring(colon + 1));
            all.add(new Span(start, end, nlp.substring(start, end), e.getValue()));
        }
        all.sort((a, b) -> a.start != b.start ? Integer.compare(a.start, b.start) : Integer.compare(b.length(), a.length()));
        List<Span> kept = new ArrayList<>();
        int lastEnd = -1;
        for (Span s : all) {
            if (s.start >= lastEnd) {
                kept.add(s);
                lastEnd = s.end;
            }
        }
        return kept;
    }

    // ── AI ──

    /**
     * prompt 只带变量路径（数组折叠为第 1 组）；值仅对"已精确出现在 NLP 中"的变量附带。
     * 同时返回"发给 AI 的变量清单"供界面展示。
     */
    private static Prompt buildPrompt(String nlp, Map<String, String> vars, List<Span> exactSpans) {
        Set<String> appeared = new LinkedHashSet<>();
        for (Span s : exactSpans) appeared.addAll(s.variables);
        Map<String, String> foldedVars = VariablePath.foldArrays(vars);
        JSONArray variables = new JSONArray();
        List<VariableInfo> infos = new ArrayList<>();
        for (Map.Entry<String, String> e : foldedVars.entrySet()) {
            boolean withValue = appeared.contains(e.getKey());
            JSONObject v = new JSONObject();
            v.set("name", e.getKey());
            if (withValue) v.set("value", e.getValue() == null ? "" : e.getValue().trim());
            variables.add(v);
            VariableInfo info = new VariableInfo();
            info.setName(e.getKey());
            info.setValueIncluded(withValue);
            infos.add(info);
        }
        JSONArray ambiguous = new JSONArray();
        Set<String> seenAmb = new LinkedHashSet<>();
        for (Span s : exactSpans) {
            if (s.variables.size() > 1 && seenAmb.add(s.text)) {
                ambiguous.add(new JSONObject().set("text", s.text).set("candidates", s.variables));
            }
        }
        JSONObject root = new JSONObject();
        root.set("variables", variables);
        root.set("ambiguous", ambiguous);
        root.set("text", nlp);
        root.set("outputKeys", new JSONArray().put("mappings").put("disambiguate").put("newVariables"));
        return new Prompt(root.toString(), infos, foldedVars.size() < vars.size());
    }

    /**
     * 解析并校验 AI 输出，结果合并进 proposal，并返回每条映射的校验结论（trace）。
     * 整体不合法（空 / 非 JSON）抛 IllegalArgumentException（调用方降级）。
     */
    private static List<Verdict> applyAi(String raw, String nlp, Map<String, String> vars,
                                         List<Span> exactSpans, Proposal p) {
        if (raw == null || raw.isBlank()) throw new IllegalArgumentException("AI returned empty content");
        JSONObject root = parseJsonObject(raw);
        if (root == null) throw new IllegalArgumentException("AI output is not valid JSON");

        // 已占用区间：精确匹配（占位符区域在 findOccurrences 内已排除）
        List<int[]> taken = new ArrayList<>();
        for (Span s : exactSpans) taken.add(new int[]{s.start, s.end});

        List<Verdict> verdicts = new ArrayList<>();
        // 校验基准：折叠后的变量清单（AI 只看得到第 1 组），下标泛化为 [*] 后接受任意下标
        List<String> patterns = VariablePath.patternsOf(VariablePath.foldArrays(vars));

        // mappings：语义映射
        JSONArray mappings = root.getJSONArray("mappings");
        if (mappings != null) {
            Set<String> seen = new LinkedHashSet<>();
            for (int i = 0; i < mappings.size(); i++) {
                JSONObject o = mappings.getJSONObject(i);
                String text = o == null ? null : trimOrNull(o.getStr("text"));
                String variable = o == null ? null : trimOrNull(o.getStr("variable"));
                Verdict verdict = verdict("mapping", variable, text);
                verdicts.add(verdict);
                if (text == null || variable == null) { verdict.setReason("格式不合法"); continue; }
                if (VariablePath.invalidReason(variable) != null) { verdict.setReason("路径语法非法"); continue; }
                if (!VariablePath.matchesPattern(variable, patterns)) { verdict.setReason("变量不存在"); continue; }
                if (text.length() < MIN_SEMANTIC_LENGTH || text.length() > MAX_SEMANTIC_LENGTH) { verdict.setReason("片段长度不合法"); continue; }
                if (isVariableValue(text, vars)) { verdict.setReason("片段等于变量值"); continue; }
                if (!seen.add(variable + "\u0000" + text)) { verdict.setReason("重复条目"); continue; }
                List<int[]> occ = findOccurrences(nlp, text, false);
                if (occ.isEmpty()) { verdict.setReason("片段不在原文中"); continue; }
                List<int[]> accepted = new ArrayList<>();
                for (int[] r : occ) {
                    if (!overlapsAny(r[0], r[1], taken)) accepted.add(r);
                }
                if (accepted.isEmpty()) { verdict.setReason("与精确匹配重叠"); continue; }
                Item item = new Item();
                variable = qualifyIfUnambiguous(variable, vars);
                item.setId(variable + "|" + text);
                item.setVariable(variable);
                item.setKind(KIND_SEMANTIC);
                item.setText(text);
                item.setValue(vars.get(variable));
                item.setAiDecided(true);
                List<String> alternatives = validAlternatives(o.get("also"), variable, patterns);
                if (!alternatives.isEmpty()) item.setAlternatives(alternatives);
                for (int[] r : accepted) {
                    taken.add(r);
                    item.getOccurrences().add(occurrence(nlp, r[0], r[1], indexOf(nlp, text, false, r[0]), variable));
                }
                p.getItems().add(item);
                verdict.setAccepted(true);
            }
        }

        // disambiguate：同值多变量选谁
        JSONArray dis = root.getJSONArray("disambiguate");
        List<Verdict> disVerdicts = new ArrayList<>();
        if (dis != null) {
            Set<String> decided = new LinkedHashSet<>();
            for (int i = 0; i < dis.size(); i++) {
                JSONObject o = dis.getJSONObject(i);
                String text = o == null ? null : trimOrNull(o.getStr("text"));
                String variable = o == null ? null : trimOrNull(o.getStr("variable"));
                Verdict verdict = verdict("disambiguate", variable, text);
                disVerdicts.add(verdict);
                if (text == null || variable == null || !decided.add(text)) { verdict.setReason("格式不合法"); continue; }
                boolean applied = false;
                for (Item item : p.getItems()) {
                    if (KIND_DISAMBIGUATE.equals(item.getKind()) && text.equals(item.getText())
                            && item.getCandidates() != null && item.getCandidates().contains(variable)) {
                        // 两边都有的条目只把模型倾向的候选排到前面，不替用户选择来源
                        if (item.isRequireChoice()) {
                            List<String> ordered = new ArrayList<>();
                            ordered.add(variable);
                            for (String c : item.getCandidates()) if (!c.equals(variable)) ordered.add(c);
                            item.setCandidates(ordered);
                            item.setAiDecided(true);
                            applied = true;
                            continue;
                        }
                        item.setVariable(variable);
                        item.setId(variable + "|" + text);
                        item.setAiDecided(true);
                        List<String> alternatives = new ArrayList<>();
                        for (String alt : validAlternatives(o.get("also"), variable, patterns)) {
                            if (item.getCandidates().contains(alt) && !alternatives.contains(alt)) alternatives.add(alt);
                        }
                        item.setAlternatives(alternatives);
                        applied = true;
                    }
                }
                if (applied) verdict.setAccepted(true); else verdict.setReason("候选变量不合法");
            }
        }
        verdicts.addAll(disVerdicts);
        verdicts.addAll(applyNewVariables(root.getJSONArray("newVariables"), nlp, vars, patterns, taken, p));
        return verdicts;
    }

    /**
     * 新变量建议：环境里没有对应变量的取值，模型建议一个新变量名。
     * 逐字出现在原文、不与已采纳的匹配重叠、变量名合法且不与现有变量重名才采纳。
     */
    private static List<Verdict> applyNewVariables(JSONArray arr, String nlp, Map<String, String> vars,
                                                  List<String> patterns, List<int[]> taken, Proposal p) {
        List<Verdict> verdicts = new ArrayList<>();
        if (arr == null) return verdicts;
        Set<String> seenText = new LinkedHashSet<>();
        Set<String> seenName = new LinkedHashSet<>();
        for (int i = 0; i < arr.size(); i++) {
            JSONObject o = arr.getJSONObject(i);
            String text = o == null ? null : trimOrNull(o.getStr("text"));
            String name = o == null ? null : trimOrNull(o.getStr("name"));
            Verdict verdict = verdict("newVariable", name, text);
            verdicts.add(verdict);
            if (text == null || name == null) { verdict.setReason("格式不合法"); continue; }
            if (text.length() < minLengthFor(text) || text.length() > MAX_SEMANTIC_LENGTH) { verdict.setReason("片段长度不合法"); continue; }
            if (VariablePath.invalidReason(name) != null) { verdict.setReason("变量名非法"); continue; }
            // 新变量会成为某个来源的顶层变量：不能与用例变量 / 环境变量的任一顶层名重复，也不能是保留名
            if (VariablePath.matchesPattern(name, patterns) || isTopLevelName(name, vars)
                    || CaseVariables.isReserved(name)) { verdict.setReason("变量已存在"); continue; }
            if (isVariableValue(text, vars)) { verdict.setReason("片段等于变量值"); continue; }
            if (!seenText.add(text) || !seenName.add(name)) { verdict.setReason("重复条目"); continue; }
            List<int[]> occ = findOccurrences(nlp, text, true);
            if (occ.isEmpty()) { verdict.setReason("片段不在原文中"); continue; }
            List<int[]> accepted = new ArrayList<>();
            for (int[] r : occ) {
                if (!overlapsAny(r[0], r[1], taken)) accepted.add(r);
            }
            if (accepted.isEmpty()) { verdict.setReason("与已有匹配重叠"); continue; }
            NewItem item = new NewItem();
            item.setText(text);
            item.setName(name);
            item.setReason(trimOrNull(o.getStr("reason")));
            for (int[] r : accepted) {
                taken.add(r);
                item.getOccurrences().add(occurrence(nlp, r[0], r[1], indexOf(nlp, text, true, r[0]), name));
            }
            p.getNewVariables().add(item);
            verdict.setAccepted(true);
        }
        return verdicts;
    }

    private static Verdict verdict(String type, String variable, String text) {
        Verdict v = new Verdict();
        v.setType(type);
        v.setVariable(variable);
        v.setText(text);
        return v;
    }

    /** 模型给的"其它可能变量"：只保留存在、且不与首选重复的，保持模型给出的顺序 */
    private static List<String> validAlternatives(Object raw, String chosen, List<String> patterns) {
        List<String> out = new ArrayList<>();
        if (!(raw instanceof JSONArray)) return out;
        JSONArray arr = (JSONArray) raw;
        for (int i = 0; i < arr.size() && out.size() < 3; i++) {
            String alt = trimOrNull(arr.getStr(i));
            if (alt == null || alt.equals(chosen) || out.contains(alt)) continue;
            if (VariablePath.invalidReason(alt) != null || !VariablePath.matchesPattern(alt, patterns)) continue;
            out.add(alt);
        }
        return out;
    }

    private static JSONObject parseJsonObject(String raw) {
        try {
            String s = raw.trim().replaceFirst("^```(?:json)?\\s*", "").replaceFirst("\\s*```$", "");
            int a = s.indexOf('{');
            int b = s.lastIndexOf('}');
            if (a < 0 || b <= a) return null;
            return JSONUtil.parseObj(s.substring(a, b + 1));
        } catch (RuntimeException e) {
            log.warn("[Parameterize] AI 输出解析失败: {} | {}", e.getMessage(), raw);
            return null;
        }
    }

    private static boolean isVariableValue(String text, Map<String, String> vars) {
        for (String v : vars.values()) {
            if (v != null && text.equals(v.trim())) return true;
        }
        return false;
    }

    /** 同值多变量的确定性兜底：路径层级浅者优先，其次路径字典序 */
    private static String chooseFallback(List<String> candidates) {
        String best = null;
        for (String c : candidates) {
            if (best == null) {
                best = c;
                continue;
            }
            int depth = depthOf(c);
            int bestDepth = depthOf(best);
            if (depth < bestDepth || (depth == bestDepth && c.compareTo(best) < 0)) best = c;
        }
        return best;
    }

    /** 路径层级：段数（非法路径按最大层级处理，排到最后） */
    private static int depthOf(String path) {
        try {
            return VariablePath.parse(path).size();
        } catch (IllegalArgumentException e) {
            return Integer.MAX_VALUE;
        }
    }

    // ── 工具 ──

    private static String trimOrNull(String s) {
        if (s == null) return null;
        String t = s.trim();
        return t.isEmpty() ? null : t;
    }

    /** 某处出现是 needle 的第几次出现（0 起） */
    private static int indexOf(String text, String needle, boolean boundary, int start) {
        List<int[]> occ = findOccurrences(text, needle, boundary);
        for (int i = 0; i < occ.size(); i++) {
            if (occ.get(i)[0] == start) return i;
        }
        return 0;
    }

    /**
     * 候选里是否同时存在 {@code case.P} 与 {@code env.P}（同一路径两边都有）。
     * 路径不同、仅值相同的候选不算。
     */
    static boolean hasCrossSourceDuplicate(List<String> candidates) {
        if (candidates == null || candidates.size() < 2) return false;
        Set<String> casePaths = new HashSet<>();
        Set<String> envPaths = new HashSet<>();
        for (String c : candidates) {
            CaseVariables.Qualified q = CaseVariables.split(c);
            if (q == null) continue;
            (CaseVariables.CASE_PREFIX.equals(q.getSource()) ? casePaths : envPaths).add(q.getPath());
        }
        for (String p : casePaths) if (envPaths.contains(p)) return true;
        return false;
    }

    /** 名字是否已是用例变量或环境变量（任一来源）的顶层变量名 */
    static boolean isTopLevelName(String name, Map<String, String> qualifiedVars) {
        if (name == null) return false;
        for (String key : qualifiedVars.keySet()) {
            CaseVariables.Qualified q = CaseVariables.split(key);
            String path = q == null ? key : q.getPath();
            int dot = path.indexOf('.');
            int bracket = path.indexOf('[');
            int cut = bracket < 0 ? dot : (dot < 0 ? bracket : Math.min(dot, bracket));
            String top = cut < 0 ? path : path.substring(0, cut);
            if (top.equals(name)) return true;
        }
        return false;
    }

    /**
     * 模型输出省略了来源前缀时补全：路径只在一边存在 → 补成带前缀的名字；两边都有或都不存在 → 原样返回
     * （两边都有的由本地精确匹配标记为待选择，语义映射阶段不越权）。
     */
    static String qualifyIfUnambiguous(String variable, Map<String, String> vars) {
        if (variable == null || CaseVariables.split(variable) != null) return variable;
        boolean inCase = vars.containsKey(CaseVariables.qualify(CaseVariables.CASE_PREFIX, variable));
        boolean inEnv = vars.containsKey(CaseVariables.qualify(CaseVariables.ENV_PREFIX, variable));
        if (inCase && !inEnv) return CaseVariables.qualify(CaseVariables.CASE_PREFIX, variable);
        if (inEnv && !inCase) return CaseVariables.qualify(CaseVariables.ENV_PREFIX, variable);
        return variable;
    }

    private static Occurrence occurrence(String nlp, int start, int end, int index, String variable) {
        Occurrence o = new Occurrence();
        o.setIndex(index);
        int lineStart = start == 0 ? 0 : nlp.lastIndexOf('\n', start - 1) + 1;
        int lineEnd = nlp.indexOf('\n', Math.max(end - 1, 0));
        if (lineEnd < 0) lineEnd = nlp.length();
        String line = nlp.substring(lineStart, lineEnd);
        if (line.endsWith("\r")) line = line.substring(0, line.length() - 1);
        int lineNo = 1;
        for (int i = 0; i < start; i++) if (nlp.charAt(i) == '\n') lineNo++;
        o.setLine(lineNo);
        o.setBefore(line);
        o.setAfter(line.substring(0, start - lineStart) + "${" + variable + "}" + line.substring(end - lineStart));
        return o;
    }

    /** 按 (start asc, length desc) 顺序把替换结果写入 out；与已套用区间重叠的跳过。返回实际套用数 */
    private static int replaceInto(String text, List<Span> repl, StringBuilder out) {
        repl.sort((a, b) -> a.start != b.start ? Integer.compare(a.start, b.start) : Integer.compare(b.length(), a.length()));
        int lastEnd = 0;
        int applied = 0;
        for (Span s : repl) {
            if (s.start < lastEnd) continue;
            out.append(text, lastEnd, s.start).append("${").append(s.variables.get(0)).append('}');
            lastEnd = s.end;
            applied++;
        }
        out.append(text, lastEnd, text.length());
        return applied;
    }

}
