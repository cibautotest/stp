package com.smarttesting.platform.service;

import cn.hutool.http.HttpRequest;
import cn.hutool.http.HttpResponse;
import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.smarttesting.platform.entity.AiConfig;
import com.smarttesting.platform.model.ActionStep;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;
import java.net.HttpURLConnection;
import java.net.URL;
import java.io.OutputStream;

/**
 * YAML 脚本生成服务 (对应规范: yaml-script-generation)
 * 将自然语言测试步骤转换为 Midscene 兼容的 YAML 任务流
 *
 * 改造：调用 AI 模型智能拆解 NLP 步骤并匹配最合适的 Midscene action 类型
 */
@Service
public class YamlGeneratorService {

    private static final Logger log = LoggerFactory.getLogger(YamlGeneratorService.class);

    /**
     * Midscene YAML 生成的系统提示词
     * 职责：①把口语化/非标准步骤标准化为清晰分步 ②登录步骤独立 task ③动态值自动识别并标记不可缓存
     */
    static final String YAML_SYSTEM_PROMPT =
            "You generate executable Midscene YAML. Return ONLY valid YAML, without markdown fences. " +
            "Include web.url if the instruction contains a URL. Include exactly one tasks item and a flow of Midscene actions " +
            "(ai, aiTap, aiInput, aiAssert, aiWaitFor, aiScroll, aiHover, sleep). Preserve the user's intent exactly.\n" +
            "步骤标准化规则（重要）：\n" +
            "1. 用户的输入可能是口语化、多个动作混在一句的非标准描述。你必须先在心里将其拆解为清晰的标准化步骤序列，再逐一生成 YAML 动作。\n" +
            "2. 每个动作只表达一件事（打开页面/输入X到Y/点击Z/断言A）。模糊指代（如“点击那个按钮”）按上下文推断为具体元素名。\n" +
            "文件操作步骤（自定义，非标准 ai 动作）：\n" +
            "1. 上传文件：- uploadFile: 上传按钮或控件描述\n    file: 文件的完整路径（如 C:\\\\test\\\\demo.pdf）\n" +
            "2. 下载文件：- downloadFile: 下载按钮或链接描述\n    file: 保存文件名（可省略，默认用服务器文件名）\n" +
            "3. 断言文件：- assertFile: 文件名（下载目录内）或完整路径\n    contains: 需要包含的文本（可选）\n    titleContains: 文件名需要包含的片段（可选）\n" +
            "4. 上传/下载/断言文件步骤必须放在 flow 中与其他步骤并列，保持执行顺序（先点击下载再断言）。\n" +
            "表单批量填写步骤（自定义，非标准 ai 动作）：\n" +
            "1. 形如「批量填写：输入[姓名]=张三；选择[用户类型]=企业用户；勾选[协议]；取消勾选[通知]；单选[性别]=男」的步骤，原样转换为一个 formFill 动作：" +
            "- formFill: [{ type: input, field: 姓名, value: 张三 }, { type: select, field: 用户类型, value: 企业用户 }, { type: check, field: 协议 }, { type: uncheck, field: 通知 }, { type: radio, field: 性别, value: 男 }]。字段名与取值照抄步骤描述，不得拆成多个 aiInput，也不得虚构字段。\n" +
            "2. 只有步骤本身是「批量填写：…」格式时才生成 formFill；其它普通输入 / 点击步骤仍用 aiInput / aiTap 等动作。\n" +
            "任务拆分规则（重要）：\n" +
            "1. 若输入内容包含登录步骤（打开登录页、输入登录名/账号、输入密码、验证码处理、点击登录按钮），必须将这些步骤放在一个 name 为「登录」的独立 task 中。\n" +
            "2. 登录之后的业务步骤放在后续 task 中（一个或多个）。\n" +
            "3. 若输入内容不包含登录步骤，正常生成业务 task 即可。\n" +
            "缓存标记规则（重要）：\n" +
            "1. 默认所有步骤都走缓存（不写 cacheable，默认 true）。\n" +
            "2. 若某一步被用户标记为 [动态]，或其内容每次执行都会变化（图形验证码、滑块、短信验证码、当前日期/时间、随机数、一次性令牌、每次不同的数据），必须在该步骤上添加：cacheable: false。即使未标记，你也要主动识别此类动态内容。\n" +
            "3. 若某一步的内容固定不变（固定账号、固定密码、固定菜单名、固定按钮、固定查询词），不要添加 cacheable。\n" +
            "4. 断言/查询类步骤（aiAssert / aiQuery / aiBoolean）本身永不缓存，无需标记。\n" +
            "5. 用户步骤中的 [动态] 标记只用于判定缓存，不要保留在最终 YAML 的 prompt 文本里。\n" +
            "占位符规则（重要）：形如 ${name} 的占位符（美元符+花括号+名称）是参数引用，必须原样保留在生成 YAML 的 prompt / value 文本中，不得改写、翻译、拆分或替换为具体值；占位符不视为动态内容，不要因其添加 cacheable: false。";

    /**
     * 生成 YAML 时注入步骤上下文（仅当请求带 stepContexts 时追加）：
     * 把上下文写进对应动作的 context 字段，不污染业务指令文本。
     */
    static final String STEP_CONTEXT_SYSTEM_PROMPT =
            "\n步骤上下文规则（重要）：\n" +
            "1. 用户消息末尾的【步骤上下文补充】只用于生成 YAML 的 context 字段，不是业务步骤，也不要写成动作。\n" +
            "2. 某一步带有 [步骤上下文] 时，必须在该步骤对应的所有 flow 动作上添加 context 字段（YAML 字符串，可用 | 多行块），内容照抄上下文原文，不得改写、翻译、省略或合并；上下文中的 ${...} 占位符必须原样保留。\n" +
            "3. 上下文只写在 context 字段里，绝不能写进 aiAct/aiTap/aiInput 等动作的提示词或 value 文本里。\n" +
            "4. 上下文只属于它标注的那一步；该步拆出的多个动作都带同一 context；不要给没有标注上下文的步骤添加 context。\n" +
            "5. 没有 [步骤上下文] 标注的步骤不要生成 context 字段。";

    private static final Pattern URL_PATTERN = Pattern.compile(
            "https?://[^\\s，,，\\u4e00-\\u9fa5]+"
    );

    /** 组装实际发给模型的系统提示词：仅当带步骤上下文时追加 context 生成规则 */
    static String buildSystemPrompt(String stepContexts) {
        boolean hasContexts = com.smarttesting.platform.util.StepContexts.parseLenient(stepContexts).size() > 0;
        return hasContexts ? YAML_SYSTEM_PROMPT + STEP_CONTEXT_SYSTEM_PROMPT : YAML_SYSTEM_PROMPT;
    }

    /**
     * 组装用户消息：原样保留 nlp 文本，末尾追加步骤上下文补充（非空行序号 0-based → 展示为第 N+1 行）。
     * 这样上下文不会混入业务步骤描述，模型可明确按行号对应到生成的动作上。
     */
    static String buildUserContent(String nlp, String stepContexts) {
        Map<Integer, String> contexts = com.smarttesting.platform.util.StepContexts.parseLenient(stepContexts);
        if (contexts.isEmpty()) return nlp;
        StringBuilder sb = new StringBuilder(nlp);
        sb.append("\n\n【步骤上下文补充（仅用于生成 YAML 的 context 字段，不是业务步骤）】\n");
        for (Map.Entry<Integer, String> e : contexts.entrySet()) {
            String ctx = e.getValue().trim();
            if (ctx.isEmpty()) continue;
            sb.append("- 第 ").append(e.getKey() + 1).append(" 行：[步骤上下文] ").append(ctx).append("\n");
        }
        return sb.toString().trim();
    }

    @Resource
    private AiConfigService aiConfigService;

    /**
     * 从 NLP 文本中提取 URL
     */
    public String extractUrl(String nlp) {
        if (nlp == null || nlp.isBlank()) {
            return null;
        }
        Matcher matcher = URL_PATTERN.matcher(nlp);
        return matcher.find() ? matcher.group() : null;
    }

    /**
     * 从 NLP 文本生成 Midscene YAML 任务流
     * 调用 AI 模型智能拆解步骤 + 匹配最合适的 action 类型
     */
    public String generateYaml(String nlp) {
        return generateYaml(nlp, null);
    }

    /** 带步骤上下文生成 YAML（stepContexts 为 JSON 稀疏对象字符串；null/空时与旧行为一致） */
    public String generateYaml(String nlp, String stepContexts) {
        if (nlp == null || nlp.isBlank()) {
            throw new IllegalArgumentException("NLP instruction must not be empty");
        }
        AiConfig config = aiConfigService.getCurrentConfig();
        if (config == null || config.getApiKey() == null || config.getApiKey().isBlank()) {
            throw new IllegalStateException("AI configuration is unavailable");
        }
        try {
            JSONObject body = new JSONObject();
            body.set("model", config.getModelName());
            body.set("temperature", 0.1);
            JSONArray messages = new JSONArray();
            JSONObject system = new JSONObject();
            system.set("role", "system");
            system.set("content", buildSystemPrompt(stepContexts));
            messages.add(system);
            JSONObject user = new JSONObject();
            user.set("role", "user");
            user.set("content", buildUserContent(nlp, stepContexts));
            messages.add(user);
            body.set("messages", messages);
            String apiUrl = config.getBaseUrl().replaceAll("/+$", "") + "/chat/completions";
            HttpResponse response = HttpRequest.post(apiUrl).header("Authorization", "Bearer " + config.getApiKey())
                    .header("Content-Type", "application/json").body(body.toString()).timeout(60000).execute();
            if (!response.isOk()) throw new IllegalStateException("AI request failed: HTTP " + response.getStatus());
            String content = JSONUtil.parseObj(response.body()).getJSONArray("choices").getJSONObject(0)
                    .getJSONObject("message").getStr("content");
            String yaml = content == null ? "" : content.trim().replaceFirst("^```(?:yaml)?\\s*", "").replaceFirst("\\s*```$", "");
            if (!yaml.contains("tasks:")) throw new IllegalStateException("AI did not return a valid Midscene YAML script");
            return yaml;
        } catch (IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("AI YAML generation failed: " + e.getMessage(), e);
        }
    }

    /** Streams the model response and returns the complete response after the stream ends. */
    public String generateYamlStream(String nlp, Consumer<String> onReasoning, Consumer<String> onChunk) {
        return generateYamlStream(nlp, null, onReasoning, onChunk);
    }

    /** 带步骤上下文流式生成 YAML（stepContexts 为 JSON 稀疏对象字符串；null/空时与旧行为一致） */
    public String generateYamlStream(String nlp, String stepContexts, Consumer<String> onReasoning, Consumer<String> onChunk) {
        if (nlp == null || nlp.isBlank()) throw new IllegalArgumentException("NLP instruction must not be empty");
        AiConfig config = aiConfigService.getCurrentConfig();
        if (config == null || config.getApiKey() == null || config.getApiKey().isBlank()) throw new IllegalStateException("AI configuration is unavailable");
        try {
            JSONObject body = new JSONObject();
            body.set("model", config.getModelName()); body.set("temperature", 0.1); body.set("stream", true);
            JSONArray messages = new JSONArray();
            messages.add(new JSONObject().set("role", "system").set("content", buildSystemPrompt(stepContexts)));
            messages.add(new JSONObject().set("role", "user").set("content", buildUserContent(nlp, stepContexts))); body.set("messages", messages);
            String apiUrl = config.getBaseUrl().replaceAll("/+$", "") + "/chat/completions";
            StringBuilder complete = new StringBuilder();
            HttpURLConnection connection = (HttpURLConnection) new URL(apiUrl).openConnection();
            connection.setRequestMethod("POST"); connection.setDoOutput(true); connection.setConnectTimeout(15000); connection.setReadTimeout(120000);
            connection.setRequestProperty("Authorization", "Bearer " + config.getApiKey()); connection.setRequestProperty("Content-Type", "application/json; charset=utf-8"); connection.setRequestProperty("Accept", "text/event-stream");
            byte[] requestBody = body.toString().getBytes(StandardCharsets.UTF_8);
            connection.setFixedLengthStreamingMode(requestBody.length);
            try (OutputStream output = connection.getOutputStream()) { output.write(requestBody); output.flush(); }
            int status = connection.getResponseCode();
            if (status < 200 || status >= 300) throw new IllegalStateException("AI request failed: HTTP " + status);
            log.info("[YamlStream] upstream connected: model={}, HTTP={}", config.getModelName(), status);
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(connection.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (!line.startsWith("data:")) { if (!line.isBlank()) log.debug("[YamlStream] upstream line: {}", line); continue; }
                    String data = line.substring(5).trim(); if ("[DONE]".equals(data)) break;
                    try {
                        JSONObject delta = JSONUtil.parseObj(data).getJSONArray("choices").getJSONObject(0).getJSONObject("delta");
                        String reasoning = delta.getStr("reasoning_content");
                        if (reasoning != null && !reasoning.isEmpty()) {
                            onReasoning.accept(reasoning);
                        }
                        String chunk = delta.getStr("content");
                        if (chunk != null && !chunk.isEmpty()) {
                            complete.append(chunk);
                            onChunk.accept(chunk);
                        }
                    } catch (Exception e) { log.debug("[YamlStream] ignored upstream event: {}", data, e); }
                }
            } finally {
                connection.disconnect();
            }
            String yaml = complete.toString().trim().replaceFirst("^```(?:yaml)?\\s*", "").replaceFirst("\\s*```$", "");
            if (!yaml.contains("tasks:")) throw new IllegalStateException("AI did not return a valid Midscene YAML script");
            return yaml;
        } catch (IllegalStateException e) { throw e; }
        catch (Exception e) { throw new IllegalStateException("AI YAML generation failed: " + e.getMessage(), e); }
    }

    /** nlp-to-steps 保守结构化提示词：默认 act，仅明确提取/断言/精确动作才类型化；宁可留 NL 不可错拆。 */
    static final String STEPS_SYSTEM_PROMPT =
            "你是测试步骤编排助手。把用户的自然语言测试意图拆解为统一步骤列表，仅输出纯 JSON 数组（不要 markdown 围栏、不要解释）。\n"
            + "每个步骤对象字段：id（短唯一串如 s1）、type、name（简短中文名）、params（按类型）、cacheable（布尔）、output（仅提取类）。\n"
            + "保守结构化原则：默认 type=\"act\"（params.text=该步意图一句话，AI 自动规划）；仅当意图明确时才用类型化步骤：\n"
            + "- 明确提取数据→query(params.demand,output=\"runtime.xxx\")；判断真假→boolean(params.prompt,output)；提取数字→number；提取文本→string；问答→ask(params.question,output)。\n"
            + "- 明确断言/验证→assert(params.assertion)；明确等待条件→waitFor(params.condition,timeout)；固定等待→sleep(params.ms)。\n"
            + "- 明确单动作：点击→tap(params.locate)；输入→input(params.locate,value,mode)；悬停→hover；打开网址→gotoUrl(params.url)；按键→keyboardPress(params.key)。\n"
            + "- 下拉选择→select(params.locate,option)；日期→datePicker(params.locate,date)；勾选→check(params.locate,state)。\n"
            + "规则：${case.xxx}/${env.xxx} 占位符原样保留不要解析；验证码/日期/随机数等动态内容 cacheable=false，其余 cacheable=true；提取类 cacheable=false。\n"
            + "宁可保留 act 自然语言步骤，也不要把模糊意图错拆为精确类型。步骤顺序与用户意图一致。";

    /** 流式生成统一步骤列表 JSON（保守结构化）。返回校验后的 JSON 数组字符串。 */
    public String generateStepsStream(String nlp, Consumer<String> onReasoning, Consumer<String> onChunk) {
        if (nlp == null || nlp.isBlank()) throw new IllegalArgumentException("NLP instruction must not be empty");
        AiConfig config = aiConfigService.getCurrentConfig();
        if (config == null || config.getApiKey() == null || config.getApiKey().isBlank()) throw new IllegalStateException("AI configuration is unavailable");
        try {
            JSONObject body = new JSONObject();
            body.set("model", config.getModelName()); body.set("temperature", 0.1); body.set("stream", true);
            JSONArray messages = new JSONArray();
            messages.add(new JSONObject().set("role", "system").set("content", STEPS_SYSTEM_PROMPT));
            messages.add(new JSONObject().set("role", "user").set("content", nlp)); body.set("messages", messages);
            String apiUrl = config.getBaseUrl().replaceAll("/+$", "") + "/chat/completions";
            StringBuilder complete = new StringBuilder();
            HttpURLConnection connection = (HttpURLConnection) new URL(apiUrl).openConnection();
            connection.setRequestMethod("POST"); connection.setDoOutput(true); connection.setConnectTimeout(15000); connection.setReadTimeout(120000);
            connection.setRequestProperty("Authorization", "Bearer " + config.getApiKey()); connection.setRequestProperty("Content-Type", "application/json; charset=utf-8"); connection.setRequestProperty("Accept", "text/event-stream");
            byte[] requestBody = body.toString().getBytes(StandardCharsets.UTF_8);
            connection.setFixedLengthStreamingMode(requestBody.length);
            try (OutputStream output = connection.getOutputStream()) { output.write(requestBody); output.flush(); }
            int status = connection.getResponseCode();
            if (status < 200 || status >= 300) throw new IllegalStateException("AI request failed: HTTP " + status);
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(connection.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (!line.startsWith("data:")) continue;
                    String data = line.substring(5).trim(); if ("[DONE]".equals(data)) break;
                    try {
                        JSONObject delta = JSONUtil.parseObj(data).getJSONArray("choices").getJSONObject(0).getJSONObject("delta");
                        String reasoning = delta.getStr("reasoning_content");
                        if (reasoning != null && !reasoning.isEmpty()) onReasoning.accept(reasoning);
                        String chunk = delta.getStr("content");
                        if (chunk != null && !chunk.isEmpty()) { complete.append(chunk); onChunk.accept(chunk); }
                    } catch (Exception e) { log.debug("[StepsStream] ignored upstream event: {}", data, e); }
                }
            } finally {
                connection.disconnect();
            }
            String json = complete.toString().trim().replaceFirst("^```(?:json)?\\s*", "").replaceFirst("\\s*```$", "");
            if (!json.startsWith("[")) throw new IllegalStateException("AI did not return a valid steps JSON array");
            // 校验可解析且非空；补全 id/cacheable 默认值
            List<java.util.Map<String, Object>> steps = com.smarttesting.platform.util.Steps.parse(json);
            if (steps.isEmpty()) throw new IllegalStateException("AI returned empty steps");
            int i = 0;
            for (java.util.Map<String, Object> s : steps) {
                s.putIfAbsent("id", "s" + (i++));
                String type = String.valueOf(s.getOrDefault("type", "act"));
                s.putIfAbsent("type", type);
                s.putIfAbsent("cacheable", com.smarttesting.platform.util.Steps.defaultCacheable(type));
            }
            return com.smarttesting.platform.util.Steps.toJson(steps);
        } catch (IllegalStateException e) { throw e; }
        catch (Exception e) { throw new IllegalStateException("AI steps generation failed: " + e.getMessage(), e); }
    }

    /**
     * 智能拆解 NLP 为 ActionStep 列表（本地解析 + AI 降级）
     */
    public List<ActionStep> nlpToActions(String nlp) {
        // Step 1: 按中文逗号拆分为独立步骤
        String[] segments = nlp.split("，");
        List<ActionStep> steps = new ArrayList<>();
        boolean hasUrl = false;

        for (String seg : segments) {
            String s = seg.trim();
            if (s.isEmpty()) continue;

            if (s.startsWith("打开") || s.startsWith("访问") || s.startsWith("进入") || s.startsWith("浏览")) {
                // URL 导航 → ai
                steps.add(new ActionStep("ai", s));
                hasUrl = true;

            } else if (s.startsWith("输入") || s.startsWith("键入") || s.startsWith("填写") || s.startsWith("填入")) {
                // 输入操作 → aiInput (拆 prompt + value)
                String inputValue = extractInputValue(s);
                ActionStep step = new ActionStep("aiInput", "搜索输入框");
                step.setValue(inputValue);
                steps.add(step);

            } else if (s.startsWith("点击") || s.startsWith("单击") || s.startsWith("按下")) {
                // 点击操作 → aiTap
                String target = s.replaceAll("^(点击|单击|按下)", "").trim();
                if (target.isEmpty()) target = s;
                steps.add(new ActionStep("aiTap", target));

            } else if (s.startsWith("断言") || s.startsWith("验证") || s.startsWith("检查") || s.startsWith("确认")) {
                // 断言操作 → aiAssert
                steps.add(new ActionStep("aiAssert", s));

            } else if (s.startsWith("等待")) {
                ActionStep step = new ActionStep("sleep", "3000");
                step.setValue("3000");
                steps.add(step);

            } else if (s.startsWith("滚动") || s.startsWith("拖动") || s.startsWith("拖拽") || s.startsWith("下滑") || s.startsWith("上滑")) {
                steps.add(new ActionStep("aiScroll", s));

            } else if (s.startsWith("悬停")) {
                steps.add(new ActionStep("aiHover", s));

            } else {
                // 未匹配的片段 → 尝试 AI
                ActionStep aiStep = tryAiSplit(s);
                if (aiStep != null) {
                    steps.add(aiStep);
                } else {
                    steps.add(new ActionStep("ai", s));
                }
            }
        }

        // 如果没有任何 URL → 在开头插入 url 打开步骤
        if (!hasUrl && steps.size() >= 1) {
            steps.add(0, new ActionStep("ai", "打开" + nlp));
        }

        log.info("[YamlGen] Split NLP into {} steps", steps.size());
        return steps.isEmpty() ? fallbackActions(nlp) : steps;
    }

    /**
     * 从"输入 xxx"中提取输入值
     */
    private String extractInputValue(String text) {
        return text.replaceAll("^(输入|键入|填写|填入)\\s*", "").trim();
    }

    /**
     * 尝试用 AI 识别单个未匹配片段
     */
    private ActionStep tryAiSplit(String segment) {
        AiConfig config = aiConfigService.getCurrentConfig();
        if (config == null || config.getApiKey() == null || config.getApiKey().isBlank()) {
            return null;
        }
        try {
            JSONObject body = new JSONObject();
            body.set("model", config.getModelName());
            JSONArray messages = new JSONArray();
            JSONObject userMsg = new JSONObject();
            userMsg.set("role", "user");
            userMsg.set("content", "Classify this step: \"" + segment + "\". Reply with ONLY one JSON: " +
                    "{\"type\":\"ai|aiTap|aiInput|aiAssert|aiWaitFor|aiScroll|aiHover|sleep\",\"prompt\":\"...\",\"dynamic\":true|false} " +
                    "(include \"value\" for aiInput; set dynamic=true when the step involves captcha/SMS code/current date/random values so it must not be cached)");
            messages.add(userMsg);
            body.set("messages", messages);
            body.set("max_tokens", 200);

            String apiUrl = config.getBaseUrl();
            if (!apiUrl.endsWith("/")) apiUrl += "/";
            apiUrl += "chat/completions";

            HttpResponse response = HttpRequest.post(apiUrl)
                    .header("Authorization", "Bearer " + config.getApiKey())
                    .header("Content-Type", "application/json")
                    .body(body.toString())
                    .timeout(15000)
                    .execute();

            if (response.isOk()) {
                JSONObject resp = JSONUtil.parseObj(response.body());
                String content = resp.getJSONArray("choices").getJSONObject(0).getJSONObject("message").getStr("content").trim();
                JSONObject item = JSONUtil.parseObj(content);
                ActionStep step = new ActionStep();
                step.setType(item.getStr("type", "ai"));
                step.setPrompt(item.getStr("prompt", segment));
                if (item.containsKey("value")) step.setValue(item.getStr("value"));
                // 动态内容（验证码/日期/随机值）→ 生成 YAML 时输出 cacheable: false
                if (item.containsKey("dynamic")) step.setDynamic(item.getBool("dynamic"));
                return step;
            }
        } catch (Exception ignored) {}
        return null;
    }

    /**
     * 降级：整段 NLP 作为一个 ai: action
     */
    private List<ActionStep> fallbackActions(String nlp) {
        ActionStep step = new ActionStep("ai", nlp);
        return Collections.singletonList(step);
    }

    /**
     * ActionStep 列表 → YAML 字符串
     */
    private String actionsToYaml(List<ActionStep> steps) {
        StringBuilder yaml = new StringBuilder();
        yaml.append("tasks:\n");
        yaml.append("  - name: AI 测试\n");
        yaml.append("    flow:\n");

        for (ActionStep step : steps) {
            if ("sleep".equals(step.getType())) {
                // sleep: use value as milliseconds
                String ms = step.getValue() != null ? step.getValue() : "3000";
                yaml.append("      - sleep: ").append(ms).append("\n");
            } else {
                yaml.append("      - ").append(step.getType()).append(": ").append(escapeYaml(step.getPrompt())).append("\n");
            }
            // aiInput with value: add value on next line
            if ("aiInput".equals(step.getType()) && step.getValue() != null && !step.getValue().isBlank()) {
                yaml.append("        value: ").append(escapeYaml(step.getValue())).append("\n");
            }
            // 动态步骤（验证码/日期/随机值）→ 不可缓存
            if (Boolean.TRUE.equals(step.getDynamic())) {
                yaml.append("        cacheable: false\n");
            }
        }
        return yaml.toString();
    }

    /**
     * 验证 YAML 格式是否有效
     */
    public YamlValidationResult validate(String yaml) {
        if (yaml == null || yaml.isBlank()) {
            return YamlValidationResult.error("YAML content is empty");
        }
        if (!yaml.contains("tasks:")) {
            return YamlValidationResult.error("YAML must contain 'tasks' array");
        }
        return YamlValidationResult.success();
    }

    private String escapeYaml(String text) {
        if (text == null) return "";
        return text.replace("'", "''");
    }

    /**
     * YAML 验证结果
     */
    public static class YamlValidationResult {
        private final boolean valid;
        private final String message;

        private YamlValidationResult(boolean valid, String message) {
            this.valid = valid;
            this.message = message;
        }

        public static YamlValidationResult success() {
            return new YamlValidationResult(true, "OK");
        }

        public static YamlValidationResult error(String message) {
            return new YamlValidationResult(false, message);
        }

        public boolean isValid() { return valid; }
        public String getMessage() { return message; }
    }
}
