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
import java.util.function.Consumer;

/**
 * NLP 参数化的大模型调用：复用 ai_config 全局配置，非流式 /chat/completions，返回 content 原文（由调用方解析）。
 * 未配置 / 请求失败 抛 IllegalStateException，调用方降级为仅精确匹配。
 */
@Slf4j
@Service
public class ParameterizationAiClient {

    /** 非流式补全默认超时（参数化提案等短输出） */
    static final int COMPLETE_TIMEOUT_MS = 30000;

    @Resource
    private AiConfigService aiConfigService;

    /**
     * 流式调用：reasoning_content 增量回调 onReasoning，content 增量回调 onContent（与 YAML 生成同一套 SSE 解析）。
     * 读超时 120s（思考型模型前几秒可能不出字）；失败抛 IllegalStateException，调用方降级。
     */
    public void stream(String system, String user, Consumer<String> onReasoning, Consumer<String> onContent) {
        AiConfig config = aiConfigService.getCurrentConfig();
        if (config == null || config.getApiKey() == null || config.getApiKey().isBlank()) {
            throw new IllegalStateException("AI configuration is unavailable");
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
                throw new IllegalStateException("AI request failed: HTTP " + status);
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
            throw new IllegalStateException("AI configuration is unavailable");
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
                throw new IllegalStateException("AI request failed: HTTP " + response.getStatus());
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
