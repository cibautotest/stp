package com.smarttesting.platform.service;

import cn.hutool.http.HttpResponse;
import cn.hutool.http.HttpRequest;
import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.smarttesting.platform.entity.AiConfig;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * NLP 参数化的大模型调用：复用 ai_config 全局配置，非流式 /chat/completions，返回 content 原文（由调用方解析）。
 * 未配置 / 请求失败 抛 IllegalStateException，调用方降级为仅精确匹配。
 */
@Slf4j
@Service
public class ParameterizationAiClient {

    /** 非流式补全默认超时（参数化提案等短输出） */
    static final int COMPLETE_TIMEOUT_MS = 30000;

    /**
     * 模型服务调用失败的提示文案：模型名 + 状态码 + 上游错误码 + 排查方向，最终会原样显示在页面上。
     * 上游错误可能是普通 JSON，也可能是"HTTP 200 + 事件流"里夹着错误，两种都要能取到 code / message。
     */
    static String describeUpstreamError(int status, String body, String model) {
        String text = body == null ? "" : body;
        String code = null;
        String message = null;
        try {
            JSONObject root = JSONUtil.parseObj(text);
            JSONObject err = root.getJSONObject("error");
            if (err == null) err = root;
            code = err.getStr("code");
            message = err.getStr("message");
        } catch (RuntimeException ignored) {
            Matcher codeMatcher = Pattern.compile("\"code\"\\s*:\\s*\"([^\"]+)\"").matcher(text);
            if (codeMatcher.find()) code = codeMatcher.group(1);
            Matcher messageMatcher = Pattern.compile("\"message\"\\s*:\\s*\"([^\"]+)\"").matcher(text);
            if (messageMatcher.find()) message = messageMatcher.group(1);
        }
        StringBuilder sb = new StringBuilder("模型服务调用失败：模型 ").append(model).append("，HTTP ").append(status);
        if (code != null && !code.isEmpty()) sb.append("（").append(code).append("）");
        if (message != null && !message.isEmpty()) {
            sb.append("：").append(message.length() > 160 ? message.substring(0, 160) + "…" : message);
        }
        String lower = ((code == null ? "" : code) + " " + (message == null ? "" : message)).toLowerCase(Locale.ROOT);
        String hint;
        if (lower.contains("quota")) hint = "账户额度已用完，请在模型服务商控制台充值，或关闭“仅使用免费额度”";
        else if (status == 401) hint = "API Key 无效或已失效";
        else if (status == 403) hint = "API Key 没有该模型的权限";
        else if (status == 404 || lower.contains("model_not_found")) hint = "模型名称不存在";
        else if (status >= 500) hint = "模型服务内部错误，常见原因是该模型不支持对话接口（例如 realtime 模型）";
        else hint = "请检查模型配置";
        sb.append("。").append(hint).append("；请到「参数配置」检查 Base URL、模型名称和 API Key");
        return sb.toString();
    }

    @Resource
    private AiConfigService aiConfigService;

    /**
     * 流式调用：reasoning_content 增量回调 onReasoning，content 增量回调 onContent（与 YAML 生成同一套 SSE 解析）。
     * 读超时 120s（思考型模型前几秒可能不出字）；失败抛 IllegalStateException，调用方降级。
     */
    public void stream(String system, String user, Consumer<String> onReasoning, Consumer<String> onContent) {
        AiConfig config = aiConfigService.getCurrentConfig();
        if (config == null || config.getApiKey() == null || config.getApiKey().isBlank()) {
            throw new IllegalStateException("尚未配置 AI 模型，请到「参数配置」填写 Base URL、API Key 和模型名称");
        }
        try {
            JSONObject body = new JSONObject();
            body.set("model", config.getModelName());
            body.set("temperature", 0);
            body.set("stream", true);
            JSONArray messages = new JSONArray();
            messages.add(new JSONObject().set("role", "system").set("content", system));
            messages.add(new JSONObject().set("role", "user").set("content", user));
            body.set("messages", messages);
            String apiUrl = config.getBaseUrl().replaceAll("/+$", "") + "/chat/completions";
            HttpURLConnection connection = (HttpURLConnection) new URL(apiUrl).openConnection();
            connection.setRequestMethod("POST");
            connection.setDoOutput(true);
            connection.setConnectTimeout(15000);
            connection.setReadTimeout(120000);
            connection.setRequestProperty("Authorization", "Bearer " + config.getApiKey());
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            connection.setRequestProperty("Accept", "text/event-stream");
            byte[] requestBody = body.toString().getBytes(StandardCharsets.UTF_8);
            connection.setFixedLengthStreamingMode(requestBody.length);
            try (OutputStream output = connection.getOutputStream()) {
                output.write(requestBody);
                output.flush();
            }
            int status = connection.getResponseCode();
            if (status < 200 || status >= 300) {
                String err = status >= 400 ? readStream(connection.getErrorStream()) : "";
                log.warn("[Parameterize] AI stream HTTP {}: {}", status, err);
                throw new IllegalStateException(describeUpstreamError(status, err, config.getModelName()));
            }
            log.info("[Parameterize] stream upstream connected: model={}, HTTP={}", config.getModelName(), status);
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(connection.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (!line.startsWith("data:")) continue;
                    String data = line.substring(5).trim();
                    if ("[DONE]".equals(data)) break;
                    try {
                        JSONObject delta = JSONUtil.parseObj(data).getJSONArray("choices").getJSONObject(0).getJSONObject("delta");
                        String reasoning = delta.getStr("reasoning_content");
                        if (reasoning != null && !reasoning.isEmpty()) onReasoning.accept(reasoning);
                        String content = delta.getStr("content");
                        if (content != null && !content.isEmpty()) onContent.accept(content);
                    } catch (RuntimeException e) {
                        log.debug("[Parameterize] ignored upstream event: {}", data, e);
                    }
                }
            } finally {
                connection.disconnect();
            }
        } catch (IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("AI request failed: " + e.getMessage(), e);
        }
    }

    private static String readStream(InputStream in) {
        if (in == null) return "";
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) sb.append(line);
            return sb.length() > 500 ? sb.substring(0, 500) + "…" : sb.toString();
        } catch (IOException e) {
            return "";
        }
    }

    public String complete(String system, String user) {
        return complete(system, user, COMPLETE_TIMEOUT_MS);
    }

    /** 非流式补全：思考型模型要等全部生成完才返回首字节，输出较长的调用（如 NLP 优化）应传更大的 timeoutMs */
    public String complete(String system, String user, int timeoutMs) {
        AiConfig config = aiConfigService.getCurrentConfig();
        if (config == null || config.getApiKey() == null || config.getApiKey().isBlank()) {
            throw new IllegalStateException("尚未配置 AI 模型，请到「参数配置」填写 Base URL、API Key 和模型名称");
        }
        try {
            JSONObject body = new JSONObject();
            body.set("model", config.getModelName());
            body.set("temperature", 0);
            JSONArray messages = new JSONArray();
            messages.add(new JSONObject().set("role", "system").set("content", system));
            messages.add(new JSONObject().set("role", "user").set("content", user));
            body.set("messages", messages);
            String apiUrl = config.getBaseUrl().replaceAll("/+$", "") + "/chat/completions";
            HttpResponse response = HttpRequest.post(apiUrl).header("Authorization", "Bearer " + config.getApiKey())
                    .header("Content-Type", "application/json").body(body.toString()).timeout(timeoutMs).execute();
            if (!response.isOk()) {
                log.warn("[Parameterize] AI HTTP {}: {}", response.getStatus(), response.body());
                throw new IllegalStateException(describeUpstreamError(response.getStatus(), response.body(), config.getModelName()));
            }
            String content = JSONUtil.parseObj(response.body()).getJSONArray("choices").getJSONObject(0)
                    .getJSONObject("message").getStr("content");
            if (content == null || content.isBlank()) throw new IllegalStateException("AI returned empty content");
            return content;
        } catch (IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("AI request failed: " + e.getMessage(), e);
        }
    }
}
