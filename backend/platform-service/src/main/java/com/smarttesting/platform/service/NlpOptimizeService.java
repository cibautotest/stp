package com.smarttesting.platform.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smarttesting.platform.entity.Environment;
import com.smarttesting.platform.model.NlpOptimizeResult;
import com.smarttesting.platform.model.NlpOptimizeResult.Segment;
import com.smarttesting.platform.model.NlpOptimizeResult.Step;
import com.smarttesting.platform.model.ParameterizeSelection;
import com.smarttesting.platform.util.FormFillInstruction;
import com.smarttesting.platform.util.PlaceholderScanner;
import com.smarttesting.platform.util.UploadInstruction;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * NLP 优化服务：把自然语言测试步骤改写为适合视觉定位执行的结构化步骤，三个入口共用一个接口。
 * 设计要点（openspec/changes/nlp-optimize-service/design.md）：
 * - 步骤改写交给模型；参数化、{@code ${}} 占位符保护、【动态】标记由程序层保证
 * - 占位符丢失 / 空指令 / 漏步 → 该原始步骤回退为原文并标记 manual_review，不影响其他步骤
 * - full 模式：精确匹配直接替换；同值多变量 / 语义推测把最可能的结果直接替换并标为待确认，候选按可能性排序返回
 * - 模型不可用或输出不可解析 → 抛异常，不做"未优化内容当成功"的降级
 */
@Slf4j
@Service
public class NlpOptimizeService {

    public static final String MODE_FULL = "full";
    public static final String MODE_REWRITE = "rewrite";

    /** 与 Midscene 1.12.2 兼容的操作类型；文件动作为引擎自定义动作；formFill 为表单批量填写（结构化任务） */
    static final String METHOD_FORM_FILL = "formFill";
    static final Set<String> SUPPORTED_METHODS = new LinkedHashSet<>(Arrays.asList(
            "aiAct", "aiTap", "aiInput", "aiClearInput", "aiKeyboardPress", "aiScroll", "aiHover",
            "aiDoubleClick", "aiRightClick", "aiAssert", "aiWaitFor", "sleep", METHOD_FORM_FILL,
            "uploadFile", "downloadFile", "assertFile"));
    private static final Set<String> FILE_METHODS = new LinkedHashSet<>(Arrays.asList("uploadFile", "downloadFile", "assertFile"));
    private static final Set<String> OPERATION_TYPES = new LinkedHashSet<>(Arrays.asList("input", "click", "assert", "wait", "form", "other"));
    private static final int NEEDS_CONFIRM_CONFIDENCE = 70;
    /** 推断信息（informationSource=inferred）的放行门槛：低于此值需人工确认 */
    private static final int INFERRED_MIN_CONFIDENCE = 90;
    /** 思考型模型非流式输出要等全部生成完才返回，30s 实测会超时；与 ParameterizationAiClient 流式读取超时对齐 */
    static final int AI_TIMEOUT_MS = 120000;

    private static final Pattern DYNAMIC_PREFIX = Pattern.compile("^\\s*[\\[【]动态[\\]】]\\s*");
    private static final Pattern FILE_UPLOAD = Pattern.compile("^\\s*上传文件");
    private static final Pattern FILE_ASSERT = Pattern.compile("^\\s*断言下载文件");
    private static final Pattern FILE_DOWNLOAD = Pattern.compile("^\\s*下载[^，。；,;]{0,40}$");
    private static final Pattern BLANK_LINE = Pattern.compile("\\s*\\r?\\n\\s*");

    private static final ObjectMapper MAPPER = new ObjectMapper();

    static final String SYSTEM_PROMPT = String.join("\n",
            "你是 Web 界面自动化测试的步骤优化器。输入是按行编号的自然语言测试步骤，以及可选的测试地址和环境变量名。",
            "请把它们改写成适合视觉定位引擎执行的步骤列表。",
            "",
            "规则：",
            "1. 一个步骤只包含一个逻辑操作，即针对同一个控件的一个动作。涉及不同控件的操作必须拆成多步：例如「输入内容后点击发送 / 查询 / 登录按钮」拆成「输入」和「点击」两步，「清空后输入」拆成「清空」和「输入」两步。只有单个控件上无法用原子 API 表达的复合操作（如拖拽、下拉选择、日期控件选择）才合并为一步并用 aiAct。",
            "2. 不改变原始意图、操作对象和先后顺序；不新增用户没有描述的业务操作；不删除任何原始步骤。",
            "3. 每一步写成「操作对象 + 操作动作」，原文能确定页面名称时再加上「页面名称 + 页面区域」；输入类步骤必须写明输入内容。",
            "4. 操作与结果验证分开：验证页面状态用 aiAssert 单独成步。",
            "5. 你没有截图和页面结构信息：不得虚构原文无法推出的控件、菜单路径或页面名称。由操作语义直接对应的控件视为明确提供（informationSource 填 explicit），例如「输入账号」对应账号输入框、「点击查询」对应查询按钮，不要求用户写出控件类型，也不要因此降低 confidence。只有需要业务知识猜测的控件或路径才填 inferred 并降低 confidence。issues 只记录影响执行的关键缺失：不知道操作哪个控件、输入什么值、点击哪个按钮等；缺少页面名称、页面区域不算关键缺失，不要写入 issues，也不要因此降低 confidence。",
            "6. 形如 ${名称} 的内容是参数占位符，必须原样保留在对应步骤中，不得改名、拆分或删除。",
            "7. 不要把具体取值替换成变量，也不要改变任何业务数据的取值。",
            "8. 步骤包含验证码、短信验证码、动态口令、当前日期时间、随机数等每次执行都不同的内容时，dynamic 填 true。",
            "9. operationMethod 只能取以下值之一：aiTap 点击、aiInput 输入、aiClearInput 清空输入框、aiKeyboardPress 按键、aiScroll 滚动、aiHover 悬停、aiDoubleClick 双击、aiRightClick 右键、aiAssert 验证页面状态、aiWaitFor 等待页面状态、sleep 固定等待、formFill 表单批量填写（见规则 11）、uploadFile 上传文件（见规则 12）、downloadFile 下载文件、assertFile 校验下载的文件、aiAct 其他或连续操作。单一明确的操作优先用具体类型。",
            "10. instruction 是给执行引擎看的自然语言指令，不要包含序号、API 名称或解释。",
            "11. 表单批量填写是规则 1 的例外：当某一个原始步骤（一行）里包含两个及以上要填写的表单字段，并且都是文本输入框 / 多行文本的输入、下拉框的选择（包括需要点开再选的自定义下拉框）、复选框的勾选或取消勾选、单选框时，把这一步合并成一步，operationMethod 填 formFill，operationType 填 form，target 填「表单」，instruction 必须严格写成：批量填写：输入[字段名]=值；选择[字段名]=选项；勾选[字段名]；取消勾选[字段名]；单选[字段名]=选项（多个动作用中文分号「；」分隔，字段名用原文里的叫法，值原样照抄）。字段只有一个时不要用 formFill，仍用 aiInput 等原子操作。不要把多个原始步骤合并成一步，sourceIndex 仍按原始步骤逐行对应。点击按钮、保存提交、结果验证不要放进 formFill，保持为独立步骤；验证码、当前日期时间等每次执行都不同的内容不要放进 formFill。不得虚构原文没有的字段名或取值；无法确定字段名或取值的，instruction 保持原步骤原文。",
            "12. 文件上传步骤（选择文件、上传附件等）必须写成标准格式：上传文件 <完整路径> 到<上传控件描述>（如：上传文件 C:\\test\\demo.pdf 到上传按钮），operationMethod 填 uploadFile，operationType 填 other，target 填上传控件描述。文件路径必须逐字照抄原文（含形如 ${名称} 的占位符），不要加引号，不要改写扩展名，也不要把路径改成变量。一次只上传一个文件；上传后的结果验证单独成步。",
            "",
            "只输出 JSON，不要 markdown 代码块，格式：",
            "{\"steps\":[{\"sourceIndex\":1,\"operationMethod\":\"aiTap\",\"operationType\":\"click\",\"target\":\"登录按钮\",\"instruction\":\"点击登录页面的登录按钮\",\"dynamic\":false,\"informationSource\":\"explicit\",\"confidence\":95,\"issues\":[]}],\"warnings\":[]}",
            "sourceIndex 是该步骤来源的原始步骤行号；steps 的顺序即执行顺序。");

    @Resource
    private ParameterizationAiClient aiClient;

    @Resource
    private EnvironmentService environmentService;

    @Resource
    private NlpParameterizationService parameterizationService;

    /** 模型返回的原始步骤（未校验） */
    private static final class RawStep {
        int sourceIndex;
        String method;
        String type;
        String target;
        String instruction;
        boolean dynamic;
        String informationSource;
        int confidence = 100;
        List<String> issues = new ArrayList<>();
        boolean blankInstruction;
    }

    public NlpOptimizeResult optimize(String nlp, String projectId, String environmentId, String mode) {
        long startedAt = System.nanoTime();
        String m = mode == null || mode.isBlank() ? MODE_FULL : mode.trim().toLowerCase();
        if (!MODE_FULL.equals(m) && !MODE_REWRITE.equals(m)) {
            throw new IllegalArgumentException("mode 必须是 full / rewrite 之一");
        }
        List<String> lines = splitLines(nlp);
        if (lines.isEmpty()) {
            throw new IllegalArgumentException("nlp is required");
        }

        // full 模式先解析环境：环境非法 → IllegalArgumentException（400）
        Environment env = MODE_FULL.equals(m) ? environmentService.resolveEffective(projectId, environmentId) : null;
        Map<String, String> vars = EnvironmentService.variablesOf(env);

        boolean[] passthrough = new boolean[lines.size()];
        for (int i = 0; i < lines.size(); i++) {
            passthrough[i] = isPassthrough(lines.get(i));
        }

        Map<Integer, List<RawStep>> rawBySource = new HashMap<>();
        if (hasNonPassthrough(passthrough)) {
            String content;
            try {
                content = aiClient.complete(SYSTEM_PROMPT, buildUserPrompt(lines, passthrough, vars.keySet()), AI_TIMEOUT_MS);
            } catch (IllegalStateException e) {
                throw new IllegalStateException("AI 优化失败: " + e.getMessage(), e);
            } catch (RuntimeException e) {
                throw new IllegalStateException("AI 优化失败", e);
            }
            for (RawStep raw : parseSteps(content)) {
                rawBySource.computeIfAbsent(raw.sourceIndex, k -> new ArrayList<>()).add(raw);
            }
        }

        List<Step> steps = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            int source = i + 1;
            String line = lines.get(i);
            if (passthrough[i]) {
                steps.add(passthroughStep(source, line));
                continue;
            }
            steps.addAll(buildStepsFromRaw(source, line, rawBySource.getOrDefault(source, new ArrayList<>())));
        }
        renumber(steps);

        NlpOptimizeResult result = new NlpOptimizeResult();
        result.setMode(m);
        result.setStatus(NlpOptimizeResult.STATUS_OPTIMIZED);
        result.setSteps(steps);
        result.setNlp(joinInstructions(steps));
        if (MODE_FULL.equals(m) && !vars.isEmpty()) {
            applyParameterization(result, vars);
        }
        fillDerivedFields(result);
        log.info("[NlpOptimize] mode={}, steps={}, needsConfirmation={}, manualReview={}, applied={}, guessed={}, costMs={}",
                m, result.getSteps().size(),
                result.getSteps().stream().filter(s -> NlpOptimizeResult.STATUS_NEEDS_CONFIRMATION.equals(s.getStatus())).count(),
                result.getSteps().stream().filter(s -> NlpOptimizeResult.STATUS_MANUAL_REVIEW.equals(s.getStatus())).count(),
                result.getAppliedParameters().size(), result.getGuessedParameters().size(), (System.nanoTime() - startedAt) / 1_000_000);
        return result;
    }

    // ── 步骤组装与校验 ──

    private List<Step> buildStepsFromRaw(int source, String line, List<RawStep> derived) {
        Set<String> expected = new LinkedHashSet<>(PlaceholderScanner.names(line));
        String failure = null;
        Set<String> actual = new LinkedHashSet<>();
        if (derived.isEmpty()) {
            failure = "AI 未返回该步骤，已保留原步骤";
        } else {
            for (RawStep raw : derived) {
                if (raw.blankInstruction) {
                    failure = "AI 返回了空指令，已保留原步骤";
                    break;
                }
                actual.addAll(PlaceholderScanner.names(raw.instruction));
            }
            if (failure == null && !actual.equals(expected)) {
                failure = "参数占位符在优化中丢失或被改动，已保留原步骤";
            }
            // formFill 的落库文本就是执行引擎识别的步骤描述：模型没按「批量填写：输入[字段]=值」语法写时不替它猜字段
            if (failure == null) {
                for (RawStep raw : derived) {
                    if (METHOD_FORM_FILL.equals(raw.method.trim()) || FormFillInstruction.isFormFill(raw.instruction)) {
                        try {
                            FormFillInstruction.parse(raw.instruction);
                        } catch (IllegalArgumentException e) {
                            // 写法不标准（漏方括号、逗号分隔等）但字段和取值都还原得出 → 规范成标准格式，不回退
                            List<NlpOptimizeResult.FormFillAction> normalized = FormFillInstruction.normalizeLenient(raw.instruction);
                            if (normalized == null) {
                                log.debug("[NlpOptimize] formFill 指令不合规，已保留原步骤: instruction={}", raw.instruction);
                                failure = "AI 返回的批量填写步骤不符合「批量填写：输入[字段]=值」语法，已保留原步骤";
                                break;
                            }
                            String canonical = FormFillInstruction.format(normalized);
                            log.debug("[NlpOptimize] formFill 指令已规范化: {} -> {}", raw.instruction, canonical);
                            raw.instruction = canonical;
                        }
                    }
                    // 上传文件：写法不标准时改成「上传文件 <路径> 到<控件>」（执行引擎按这个写法预注册文件选择框）
                    String uploadFailure = normalizeUpload(raw);
                    if (uploadFailure != null) {
                        failure = uploadFailure;
                        break;
                    }
                }
            }
        }
        if (failure != null) {
            List<Step> one = new ArrayList<>(1);
            one.add(fallbackStep(source, line, failure));
            return one;
        }
        List<Step> steps = new ArrayList<>(derived.size());
        for (RawStep raw : derived) {
            steps.add(toStep(source, raw));
        }
        return steps;
    }

    /**
     * 上传文件步骤规范化：模型标了 uploadFile，或指令本身是上传动作且能唯一确定文件路径时，
     * 改写为标准写法并把操作类型记为 uploadFile。
     *
     * @return 无法规范化时给用户看的原因（调用方回退原文）；成功返回 null
     */
    private static String normalizeUpload(RawStep raw) {
        boolean declared = "uploadFile".equals(raw.method == null ? "" : raw.method.trim());
        if (!declared && !UploadInstruction.isUploadIntent(raw.instruction)) return null;
        String standard = UploadInstruction.normalize(raw.instruction);
        if (standard == null) {
            return declared ? "上传步骤里找不到唯一的文件路径，无法改成「上传文件 <路径> 到<控件>」的标准写法，已保留原步骤" : null;
        }
        raw.instruction = standard;
        if (!declared) {
            raw.method = "uploadFile";
            log.debug("[NlpOptimize] 上传步骤已规范化为标准写法: {}", standard);
        }
        return null;
    }

    private Step toStep(int source, RawStep raw) {        Step s = new Step();
        s.setSourceIndex(source);
        s.setAiProduced(true);
        boolean needsConfirmation = false;
        String method = raw.method == null ? "" : raw.method.trim();
        if (!SUPPORTED_METHODS.contains(method)) {
            String issue = method.isEmpty()
                    ? "未识别操作类型，已按 AI 通用操作处理"
                    : "操作类型 " + method + " 不在支持范围，已回退为 AI 通用操作";
            s.getIssues().add(issue);
            needsConfirmation = true;
            method = "aiAct";
        }
        s.setOperationMethod(method);
        s.setOperationType(METHOD_FORM_FILL.equals(method) ? "form" : normalizeOperationType(raw.type, method));
        s.setTarget(METHOD_FORM_FILL.equals(method) ? "表单" : raw.target == null ? "" : raw.target.trim());
        String instruction = raw.instruction.trim();
        if (raw.dynamic && !DYNAMIC_PREFIX.matcher(instruction).find()) {
            instruction = "【动态】" + instruction;
        }
        s.setInstruction(instruction);
        s.setDynamic(raw.dynamic || DYNAMIC_PREFIX.matcher(instruction).find());
        s.setInformationSource(raw.informationSource == null ? "explicit" : raw.informationSource.trim());
        // 推断信息只有置信度足够高才放行（需求文档输出样例：inferred + 90 → optimized）
        if ("inferred".equals(s.getInformationSource()) && raw.confidence < INFERRED_MIN_CONFIDENCE) {
            needsConfirmation = true;
        }
        if (raw.confidence < NEEDS_CONFIRM_CONFIDENCE) {
            needsConfirmation = true;
        }
        for (String issue : raw.issues) {
            if (issue != null && !issue.isBlank()) {
                s.getIssues().add(issue.trim());
                needsConfirmation = true;
            }
        }
        s.setConfidence(raw.confidence);
        s.setStatus(needsConfirmation ? NlpOptimizeResult.STATUS_NEEDS_CONFIRMATION : NlpOptimizeResult.STATUS_OPTIMIZED);
        return s;
    }

    private Step passthroughStep(int source, String line) {
        // 「批量填写：…」行本身就是结构化步骤描述，不送 AI；写得不合规时保留原文并提示格式
        if (FormFillInstruction.isFormFill(line)) {
            Step s;
            try {
                FormFillInstruction.parse(line);
                s = fallbackStep(source, line, null);
                s.setOperationMethod(METHOD_FORM_FILL);
                s.setOperationType("form");
                s.setTarget("表单");
            } catch (IllegalArgumentException e) {
                s = fallbackStep(source, line, "批量填写步骤格式无法识别，应形如「批量填写：输入[字段]=值；选择[字段]=选项；勾选[字段]」");
            }
            s.setDynamic(DYNAMIC_PREFIX.matcher(line).find());
            return s;
        }
        Step s = fallbackStep(source, line, null);
        s.setOperationMethod(FILE_UPLOAD.matcher(line).find() ? "uploadFile"
                : FILE_ASSERT.matcher(line).find() ? "assertFile"
                : FILE_DOWNLOAD.matcher(line).find() ? "downloadFile" : "aiAct");
        s.setOperationType("other");
        s.setDynamic(DYNAMIC_PREFIX.matcher(line).find());
        s.setStatus(NlpOptimizeResult.STATUS_OPTIMIZED);
        return s;
    }

    private Step fallbackStep(int source, String line, String issue) {
        Step s = new Step();
        s.setSourceIndex(source);
        s.setOperationMethod("aiAct");
        s.setOperationType("other");
        s.setTarget("");
        s.setInstruction(line);
        s.setConfidence(100);
        s.setInformationSource("explicit");
        if (issue != null) {
            s.getIssues().add(issue);
            s.setStatus(NlpOptimizeResult.STATUS_MANUAL_REVIEW);
        } else {
            s.setStatus(NlpOptimizeResult.STATUS_OPTIMIZED);
        }
        return s;
    }

    private static String normalizeOperationType(String type, String method) {
        String t = type == null ? "" : type.trim().toLowerCase();
        if (OPERATION_TYPES.contains(t)) return t;
        if ("aiInput".equals(method) || "aiClearInput".equals(method) || "aiKeyboardPress".equals(method)) return "input";
        if ("aiTap".equals(method) || "aiDoubleClick".equals(method) || "aiRightClick".equals(method) || "aiHover".equals(method)) return "click";
        if ("aiAssert".equals(method)) return "assert";
        if ("aiWaitFor".equals(method) || "sleep".equals(method)) return "wait";
        if (METHOD_FORM_FILL.equals(method)) return "form";
        return "other";
    }

    // ── 参数化（full 模式） ──

    /**
     * full 模式的参数化。精确匹配（值逐字等于某个变量）是可信的，直接替换；
     * 同值多变量 / 语义推测的项把最可能的结果直接替换掉并标为待确认，同时把按可能性排序的候选返回给前端，
     * 用户点一下即可换成其它候选或自定义变量。文本里已找不到的项只能作为文字建议。
     */
    private void applyParameterization(NlpOptimizeResult result, Map<String, String> vars) {
        String nlp = result.getNlp();
        NlpParameterizationService.Proposal proposal = parameterizationService.propose(nlp, vars);
        List<ParameterizeSelection> selections = new ArrayList<>();
        // 推测项按变量合并：同一变量的多处替换，用户切换时一起换
        Map<String, NlpOptimizeResult.Candidate> guessed = new LinkedHashMap<>();
        for (NlpParameterizationService.Item item : proposal.getItems()) {
            if (item == null || item.getVariable() == null || item.getText() == null) continue;
            boolean hasOccurrence = item.getOccurrences() != null && !item.getOccurrences().isEmpty();
            boolean exact = "exact".equals(item.getKind()) && hasOccurrence;
            if (!hasOccurrence) {
                result.getSuggestions().add("「" + item.getText() + "」可能与环境变量 " + item.getVariable() + " 相关，是否参数化请人工确认");
                continue;
            }
            if (!exact) {
                NlpOptimizeResult.Candidate candidate = new NlpOptimizeResult.Candidate();
                candidate.setId(item.getVariable() + "|" + item.getText());
                candidate.setKind("disambiguate".equals(item.getKind()) ? "ambiguous" : "semantic");
                candidate.setText(item.getText());
                candidate.setVariable(item.getVariable());
                candidate.setOptions(optionsOf(item, vars));
                guessed.putIfAbsent(item.getVariable(), candidate);
            }
            List<Integer> indexes = new ArrayList<>();
            for (NlpParameterizationService.Occurrence occ : item.getOccurrences()) {
                indexes.add(occ.getIndex());
            }
            selections.add(new ParameterizeSelection(item.getVariable(), item.getText(), item.getKind(), indexes));
        }
        // 环境里还没有的取值：只给建议，不自动替换（由用户决定是否加入执行环境）
        for (NlpParameterizationService.NewItem item : proposal.getNewVariables()) {
            if (item == null || item.getText() == null || item.getName() == null) continue;
            NlpOptimizeResult.NewParameter n = new NlpOptimizeResult.NewParameter();
            n.setText(item.getText());
            n.setName(item.getName());
            n.setReason(item.getReason());
            for (NlpParameterizationService.Occurrence occ : item.getOccurrences()) n.getLines().add(occ.getLine());
            result.getNewParameters().add(n);
        }
        if (selections.isEmpty()) return;

        NlpParameterizationService.ApplyResult applied = parameterizationService.apply(nlp, null, selections);
        List<String> lines = splitLines(applied == null ? null : applied.getNlp());
        if (lines.size() != result.getSteps().size()) {
            result.getWarnings().add("参数化导致步骤行数变化，已放弃本次自动替换");
            for (NlpOptimizeResult.Candidate c : guessed.values()) {
                result.getSuggestions().add("「" + c.getText() + "」可能与环境变量 " + c.getVariable() + " 相关，是否参数化请人工确认");
            }
            return;
        }
        for (int i = 0; i < lines.size(); i++) {
            result.getSteps().get(i).setInstruction(lines.get(i));
        }
        result.setNlp(joinInstructions(result.getSteps()));
        for (ParameterizeSelection sel : selections) {
            List<String> target = "exact".equals(sel.getKind()) ? result.getAppliedParameters() : result.getGuessedParameters();
            if (!target.contains(sel.getVariable())) {
                target.add(sel.getVariable());
            }
        }
        result.getCandidates().addAll(guessed.values());
        for (Step step : result.getSteps()) {
            for (String name : PlaceholderScanner.names(step.getInstruction())) {
                if (!guessed.containsKey(name)) continue;
                if (!NlpOptimizeResult.STATUS_MANUAL_REVIEW.equals(step.getStatus())) {
                    step.setStatus(NlpOptimizeResult.STATUS_NEEDS_CONFIRMATION);
                }
                step.getIssues().add("参数 ${" + name + "} 是推测结果，点击可更换");
            }
        }
    }

    /** 参数化服务排好序的候选 → 返回给前端的候选（变量名 + 当前值 + 来源） */
    private static List<NlpOptimizeResult.Option> optionsOf(NlpParameterizationService.Item item, Map<String, String> vars) {
        List<NlpOptimizeResult.Option> out = new ArrayList<>();
        for (NlpParameterizationService.RankedOption ranked : NlpParameterizationService.rankOptions(item, vars)) {
            NlpOptimizeResult.Option option = new NlpOptimizeResult.Option();
            option.setVariable(ranked.getVariable());
            option.setValue(ranked.getValue());
            option.setSource(ranked.getSource());
            out.add(option);
        }
        return out;
    }

    // ── 派生字段 ──

    private void fillDerivedFields(NlpOptimizeResult result) {
        Set<String> all = new LinkedHashSet<>();
        int needsConfirmation = 0;
        int manualReview = 0;
        for (Step s : result.getSteps()) {
            s.setParameters(PlaceholderScanner.names(s.getInstruction()));
            all.addAll(s.getParameters());
            s.setSegments(segmentsOf(s.getInstruction()));
            // formFill 的结构化动作始终取自最终步骤文本（参数化 / 候选替换后文本会变）
            if (METHOD_FORM_FILL.equals(s.getOperationMethod())) {
                try {
                    s.setActions(FormFillInstruction.parse(s.getInstruction()));
                } catch (IllegalArgumentException e) {
                    // 文本改动后不再是合法的步骤描述：不解析出动作、标为人工检查，不让整次优化失败
                    s.setActions(new ArrayList<>());
                    s.getIssues().add("批量填写步骤无法解析，请检查：" + s.getInstruction());
                    s.setStatus(NlpOptimizeResult.STATUS_MANUAL_REVIEW);
                }
            }
            if (NlpOptimizeResult.STATUS_NEEDS_CONFIRMATION.equals(s.getStatus())) needsConfirmation++;
            if (NlpOptimizeResult.STATUS_MANUAL_REVIEW.equals(s.getStatus())) manualReview++;
        }
        result.setParameters(new ArrayList<>(all));
        StringBuilder summary = new StringBuilder("共 ").append(result.getSteps().size()).append(" 步");
        if (needsConfirmation > 0) summary.append("，").append(needsConfirmation).append(" 步需要确认");
        if (manualReview > 0) summary.append("，").append(manualReview).append(" 步需要人工检查");
        if (!result.getAppliedParameters().isEmpty()) summary.append("，自动参数化 ").append(result.getAppliedParameters().size()).append(" 项");
        if (!result.getGuessedParameters().isEmpty()) summary.append("，推测参数化 ").append(result.getGuessedParameters().size()).append(" 项（请确认）");
        result.setSummary(summary.toString());
    }

    static List<Segment> segmentsOf(String instruction) {
        List<Segment> out = new ArrayList<>();
        for (PlaceholderScanner.Token token : PlaceholderScanner.tokenize(instruction)) {
            String type = token.getType() == PlaceholderScanner.TokenType.TEXT ? "text"
                    : token.getType() == PlaceholderScanner.TokenType.ESCAPE ? "escape" : "parameter";
            Segment last = out.isEmpty() ? null : out.get(out.size() - 1);
            if ("text".equals(type) && last != null && "text".equals(last.getType())) {
                last.setText(last.getText() + token.getText());
            } else {
                Segment seg = new Segment();
                seg.setType(type);
                seg.setText(token.getText());
                seg.setName(token.getName());
                out.add(seg);
            }
        }
        return out;
    }

    // ── 工具 ──

    static boolean isPassthrough(String line) {
        return DYNAMIC_PREFIX.matcher(line).find()
                || FormFillInstruction.isFormFill(line)
                || FILE_UPLOAD.matcher(line).find()
                || FILE_ASSERT.matcher(line).find()
                || FILE_DOWNLOAD.matcher(line).find();
    }

    private static boolean hasNonPassthrough(boolean[] passthrough) {
        for (boolean p : passthrough) {
            if (!p) return true;
        }
        return false;
    }

    private static String buildUserPrompt(List<String> lines, boolean[] passthrough, Set<String> variableNames) {
        StringBuilder sb = new StringBuilder();
        sb.append("可用环境变量名（仅供参考，不要把具体值替换成变量）：");
        sb.append(variableNames.isEmpty() ? "无" : String.join(", ", variableNames)).append('\n');
        sb.append("原始步骤：\n");
        for (int i = 0; i < lines.size(); i++) {
            if (!passthrough[i]) {
                sb.append(i + 1).append(". ").append(lines.get(i)).append('\n');
            }
        }
        return sb.toString();
    }

    private static List<RawStep> parseSteps(String content) {
        JsonNode root = null;
        if (content != null) {
            int start = content.indexOf('{');
            int end = content.lastIndexOf('}');
            if (start >= 0 && end > start) {
                try {
                    root = MAPPER.readTree(content.substring(start, end + 1));
                } catch (Exception e) {
                    root = null;
                }
            }
        }
        JsonNode steps = root == null ? null : root.get("steps");
        if (steps == null || !steps.isArray()) {
            throw new IllegalStateException("AI 优化结果无法解析");
        }
        List<RawStep> out = new ArrayList<>();
        for (JsonNode node : steps) {
            if (node == null || !node.isObject()) continue;
            RawStep raw = new RawStep();
            raw.sourceIndex = node.path("sourceIndex").asInt(0);
            raw.method = node.path("operationMethod").asText("");
            raw.type = node.path("operationType").asText("");
            raw.target = node.path("target").asText("");
            String instruction = node.path("instruction").asText("");
            raw.instruction = instruction == null ? "" : instruction;
            raw.blankInstruction = BLANK_LINE.matcher(raw.instruction).replaceAll(" ").trim().isEmpty();
            if (!raw.blankInstruction) {
                raw.instruction = BLANK_LINE.matcher(raw.instruction).replaceAll(" ").trim();
            }
            raw.dynamic = node.path("dynamic").asBoolean(false);
            raw.informationSource = node.path("informationSource").asText("explicit");
            raw.confidence = node.path("confidence").asInt(100);
            for (JsonNode issue : node.path("issues")) {
                if (issue.isTextual()) raw.issues.add(issue.asText());
            }
            if (raw.sourceIndex > 0) out.add(raw);
        }
        return out;
    }

    static List<String> splitLines(String text) {
        List<String> out = new ArrayList<>();
        if (text == null) return out;
        for (String line : text.split("\\r?\\n")) {
            if (!line.trim().isEmpty()) out.add(line.trim());
        }
        return out;
    }

    private static String joinInstructions(List<Step> steps) {
        StringBuilder sb = new StringBuilder();
        for (Step s : steps) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(s.getInstruction());
        }
        return sb.toString();
    }

    private static void renumber(List<Step> steps) {
        for (int i = 0; i < steps.size(); i++) {
            steps.get(i).setStepId(i + 1);
            steps.get(i).setSequence(i + 1);
        }
    }
}
