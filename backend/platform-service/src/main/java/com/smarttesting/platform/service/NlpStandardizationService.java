package com.smarttesting.platform.service;

import cn.hutool.http.HttpRequest;
import cn.hutool.http.HttpResponse;
import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.smarttesting.platform.entity.AiConfig;
import com.smarttesting.platform.util.UploadInstruction;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * NLP 标准化服务
 * 将用户/插件传入的非标准用例步骤（口语化、多动作混一句）标准化为清晰的分步描述，
 * 并为动态内容（验证码/滑块/点选/当前日期/随机值等）追加 [动态] 标签——
 * 执行引擎据此禁用 plan 缓存（缓存值必然过期）。
 *
 * AI 不可用时静默降级：返回原文（带本地关键词兜底标记）。
 */
@Service
public class NlpStandardizationService {

    private static final Logger log = LoggerFactory.getLogger(NlpStandardizationService.class);

    @Resource
    private AiConfigService aiConfigService;

    /** 动态内容关键词（与执行引擎 hasDynamicContent 保持一致） */
    private static final Pattern DYNAMIC_KEYWORD = Pattern.compile(
            "验证码|captcha|滑块|滑动验证|点选|图形码"
                    + "|短信.{0,4}(码|验证)|邮箱.{0,4}(码|验证)|邮件.{0,4}(码|验证)"
                    + "|动态(密码|口令|值)|一次性(密码|口令|验证)"
                    + "|随机(数|码|值)|验证字符"
                    + "|当前日期|今天日期|当日日期|当前时间|时间戳|uuid",
            Pattern.CASE_INSENSITIVE);

    /**
     * 标准化 NLP：优先调 AI 拆解标准化；失败降级为本地关键词标记。
     * @return 标准化后的 NLP（每行一个步骤；动态步骤行首带 [动态]）
     */
    public String standardize(String nlp) {
        if (nlp == null || nlp.isBlank()) return nlp;
        String cleaned = nlp.trim();
        return keepFormFillLines(cleaned, (block) -> standardizeBlock(block));
    }

    /** 标准化结果 + 同步重排后的步骤上下文（JSON 稀疏对象） */
    public static final class StandardizeResult {
        private final String nlp;
        private final String stepContexts;

        public StandardizeResult(String nlp, String stepContexts) {
            this.nlp = nlp;
            this.stepContexts = stepContexts;
        }

        public String getNlp() {
            return nlp;
        }

        public String getStepContexts() {
            return stepContexts;
        }
    }

    /**
     * 带步骤上下文的标准化：
     * - 带 context 的原始行与「批量填写：…」行一样原样保护（不送模型改写，避免拆句/合并导致步骤错位）；
     * - 其余连续块照常标准化；
     * - 输出后按块输出行数重算被保护行的步骤序号，context 随原步骤行迁移。
     */
    public StandardizeResult standardizeWithContexts(String nlp, String stepContextsJson) {
        Map<Integer, String> contexts = com.smarttesting.platform.util.StepContexts.parseLenient(stepContextsJson);
        if (nlp == null || nlp.isBlank() || contexts.isEmpty()) {
            String outNlp = nlp == null || nlp.isBlank() ? nlp : standardize(nlp);
            return new StandardizeResult(outNlp, com.smarttesting.platform.util.StepContexts.toJson(contexts));
        }
        String cleaned = nlp.trim();
        String[] rawLines = cleaned.split("\\R", -1);
        // 原始行索引 → 该行对应的非空行序号（0-based）
        int[] stepIndex = new int[rawLines.length];
        boolean[] hasContext = new boolean[rawLines.length];
        int seq = 0;
        for (int i = 0; i < rawLines.length; i++) {
            String line = rawLines[i].trim();
            if (line.isEmpty()) {
                stepIndex[i] = -1;
                continue;
            }
            stepIndex[i] = seq;
            hasContext[i] = contexts.containsKey(seq);
            seq++;
        }
        List<String> outLines = new ArrayList<>();
        Map<Integer, String> outContexts = new java.util.TreeMap<>();
        StringBuilder run = new StringBuilder();
        for (int i = 0; i <= rawLines.length; i++) {
            boolean protectedLine = false;
            if (i < rawLines.length) {
                String line = rawLines[i].trim();
                boolean validFormFill = false;
                if (com.smarttesting.platform.util.FormFillInstruction.isFormFill(line)) {
                    try {
                        com.smarttesting.platform.util.FormFillInstruction.parse(line);
                        validFormFill = true;
                    } catch (IllegalArgumentException ignored) {
                        // 格式不对的批量填写行按普通步骤处理（与既有行为一致）
                    }
                }
                protectedLine = !line.isEmpty() && (validFormFill || hasContext[i]);
            }
            if (i < rawLines.length && !protectedLine) {
                if (run.length() > 0) run.append('\n');
                run.append(rawLines[i]);
                continue;
            }
            if (run.length() > 0) {
                String standardized = standardizeBlock(run.toString());
                if (standardized != null && !standardized.isBlank()) {
                    for (String line : standardized.trim().split("\\R")) {
                        if (!line.isBlank()) outLines.add(line);
                    }
                }
                run.setLength(0);
            }
            if (i < rawLines.length) {
                String line = rawLines[i].trim();
                if (line.isEmpty()) {
                    // 空行不产出步骤，也不改变序号
                    continue;
                }
                int newIndex = outLines.size();
                outLines.add(line);
                if (hasContext[i]) {
                    String ctx = contexts.get(stepIndex[i]);
                    if (ctx != null && !ctx.trim().isEmpty()) outContexts.put(newIndex, ctx.trim());
                }
            }
        }
        String resultNlp = outLines.isEmpty() ? nlp : String.join("\n", outLines).trim();
        return new StandardizeResult(resultNlp, com.smarttesting.platform.util.StepContexts.toJson(outContexts));
    }

    /**
     * 「批量填写：…」行是程序生成的固定语法（执行引擎按原文解析动作，占位符也按原文解析），
     * 交给模型改写会被拆成多行普通步骤，所以原样保留，只标准化它前后的普通步骤。
     */
    @FunctionalInterface
    private interface BlockStandardizer {
        String standardize(String block);
    }

    static String keepFormFillLines(String cleaned, BlockStandardizer standardizer) {
        String[] rawLines = cleaned.split("\\R", -1);
        boolean[] isFormFill = new boolean[rawLines.length];
        boolean any = false;
        for (int i = 0; i < rawLines.length; i++) {
            if (com.smarttesting.platform.util.FormFillInstruction.isFormFill(rawLines[i])) {
                try {
                    com.smarttesting.platform.util.FormFillInstruction.parse(rawLines[i]);
                    isFormFill[i] = true;
                    any = true;
                } catch (IllegalArgumentException ignored) {
                    // 格式不对的批量填写行按普通步骤处理，交给标准化修正
                }
            }
        }
        if (!any) return standardizer.standardize(cleaned);

        List<String> out = new ArrayList<>();
        StringBuilder run = new StringBuilder();
        for (int i = 0; i <= rawLines.length; i++) {
            if (i < rawLines.length && !isFormFill[i]) {
                if (run.length() > 0) run.append('\n');
                run.append(rawLines[i]);
                continue;
            }
            if (run.length() > 0) {
                String standardized = standardizer.standardize(run.toString());
                if (standardized != null && !standardized.isBlank()) {
                    for (String line : standardized.trim().split("\\R")) {
                        if (!line.isBlank()) out.add(line);
                    }
                }
                run.setLength(0);
            }
            if (i < rawLines.length) out.add(rawLines[i].trim());
        }
        return String.join("\n", out);
    }

    private String standardizeBlock(String cleaned) {

        // 已含显式动态标签的输入：不再调 AI（结构已标准），仅统一标签格式为【动态】并给未标记的动态行补标
        if (cleaned.contains("[动态]") || cleaned.contains("【动态】")) {
            return markDynamicLocally(cleaned);
        }

        try {
            String aiResult = standardizeByAi(cleaned);
            if (aiResult != null && !aiResult.isBlank()) {
                return aiResult.trim();
            }
        } catch (Exception e) {
            log.warn("[NlpStandardize] AI 标准化失败，降级为本地关键词标记: {}", e.getMessage());
        }
        // 降级：按行拆分 + 关键词标记
        return markDynamicLocally(cleaned);
    }

    /** 调用大模型标准化：口语化输入 → 每行一个标准步骤；动态步骤行首加 [动态] */
    private String standardizeByAi(String nlp) {
        AiConfig config = aiConfigService.getCurrentConfig();
        if (config == null || config.getApiKey() == null || config.getApiKey().isBlank()) {
            return null;
        }
        JSONObject body = new JSONObject();
        body.set("model", config.getModelName());
        body.set("temperature", 0.1);
        JSONArray messages = new JSONArray();
        messages.add(new JSONObject().set("role", "system").set("content",
                "你是 UI 测试用例步骤标准化器。把用户输入的口语化/非标准测试步骤改写为标准化的分步列表：\n" +
                "1. 每行一个步骤，只表达一件事（打开页面 / 在X输入Y / 点击Z / 断言A / 等待B）。\n" +
                "2. 模糊指代（\"那个按钮\"\"这个输入框\"）按上下文推断为具体元素名。\n" +
                "3. 动态内容判定：若步骤涉及验证码（图形/数字计算/点选/滑块）、短信码、动态密码、随机数、当前日期/时间等每次执行都变的内容，在该动态值/对象前插入内联标记【动态】。\n" +
                "   示例：输入第一个【动态】普通验证码 / 输入【动态】短信验证码 / 输入【动态】当前日期。\n" +
                "   注意：标记只贴在动态值前面，不要放在行首罩住整步；一行内多个动态值可分别标注（如：输入第一个【动态】普通验证码，输入第二个【动态】数字计算验证码）。\n" +
                "4. 固定内容（固定账号、密码、菜单名、按钮名、查询词）不加任何标记。\n" +
                "5. 保留原有网址；不要增删步骤，不要解释。\n" +
                "6. 形如 ${name} 的占位符是参数引用，必须原样保留，不得改写、拆分到两行或替换为具体值。\n" +
                "文件操作步骤规范格式：\n" +
                "   上传 → 上传文件 <完整路径> 到<上传控件描述>（如：上传文件 C:\\test\\demo.pdf 到上传按钮）\n" +
                "   下载 → 下载<文件描述>（如：下载报表文件）\n" +
                "   断言 → 断言下载文件内容包含\"<文本>\" 或 断言下载文件名包含\"<片段>\"\n" +
                "输出格式：纯文本步骤列表，每行一步。"));
        messages.add(new JSONObject().set("role", "user").set("content", nlp));
        body.set("messages", messages);

        String apiUrl = config.getBaseUrl().replaceAll("/+$", "") + "/chat/completions";
        HttpResponse response = HttpRequest.post(apiUrl)
                .header("Authorization", "Bearer " + config.getApiKey())
                .header("Content-Type", "application/json")
                .body(body.toString())
                .timeout(60000)
                .execute();
        if (!response.isOk()) {
            log.warn("[NlpStandardize] AI HTTP {}: {}", response.getStatus(), response.body());
            return null;
        }
        String content = JSONUtil.parseObj(response.body()).getJSONArray("choices").getJSONObject(0)
                .getJSONObject("message").getStr("content");
        if (content == null || content.isBlank()) return null;
        String cleaned = content.trim()
                .replaceFirst("^```(?:text|markdown)?\\s*", "")
                .replaceFirst("\\s*```$", "")
                .replaceFirst("^\\d+[.、)]\\s*", "");
        // 每行去掉序号前缀（AI 可能带序号输出）
        StringBuilder sb = new StringBuilder();
        for (String line : cleaned.split("\n")) {
            String l = line.trim().replaceFirst("^[-*]?\\s*\\d+[.、)]\\s*", "");
            if (!l.isEmpty()) sb.append(l).append("\n");
        }
        return sb.length() > 0 ? sb.toString().trim() : null;
    }

    /**
     * 本地降级：按行处理；无标签的行按中文逗号/分号拆成子句（每子句一行），
     * 动态关键词命中的子句在关键词前插入内联标记【动态】；已有标签的行原样保留。
     */
    String markDynamicLocally(String nlp) {
        StringBuilder sb = new StringBuilder();
        for (String line : nlp.split("\n")) {
            String l = line.trim();
            if (l.isEmpty()) continue;
            boolean hasTag = l.contains("[动态]") || l.contains("【动态】");
            if (hasTag) {
                // 已有标签（内联或行首）：保留（统一为【动态】格式）；引擎按整行检测标签即可
                sb.append(l.replace("[动态]", "【动态】")).append("\n");
                continue;
            }
            // 逗号/分号连写的多动作行：拆成子句，每子句一行，动态子句独立标注
            String[] clauses = l.split("[，；]");
            for (String clause : clauses) {
                String c = clause.trim();
                if (c.isEmpty()) continue;
                // 上传文件：AI 不可用时也按规则改成标准写法（能唯一确定文件路径才改）
                String upload = UploadInstruction.normalize(c);
                if (upload != null) c = upload;
                java.util.regex.Matcher m = DYNAMIC_KEYWORD.matcher(c);
                if (m.find()) {
                    sb.append(new StringBuilder(c).insert(m.start(), "【动态】")).append("\n");
                } else {
                    sb.append(c).append("\n");
                }
            }
        }
        return sb.length() > 0 ? sb.toString().trim() : nlp;
    }

}
