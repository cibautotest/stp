package com.smarttesting.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Iterator;
import java.util.Map;
import java.util.TreeMap;

/** 平台客户端（JDK 自带 HttpClient）：心跳、长轮询领作业、事件上报 */
public final class PlatformClient implements Platform {

    static final String TOKEN_HEADER = "X-Node-Token";
    private static final String BASE_PATH = "/api/platform/internal/nodes";

    private final String baseUrl;
    private final String token;
    private final Duration pollTimeout;
    private final ObjectMapper json;
    private final HttpClient http;

    public PlatformClient(String baseUrl, String token, Duration pollTimeout, ObjectMapper json) {
        this.baseUrl = baseUrl == null ? "" : baseUrl.replaceAll("/+$", "");
        this.token = token;
        this.pollTimeout = pollTimeout;
        this.json = json;
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    }

    @Override
    public HeartbeatResponse heartbeat(Heartbeat request) {
        HttpResponse<String> resp = post("/heartbeat", request, Duration.ofSeconds(10));
        ensureOk(resp, "心跳");
        return read(resp.body(), HeartbeatResponse.class);
    }

    @Override
    public JobPayload poll() {
        HttpResponse<String> resp = post("/poll", null, pollTimeout.plusSeconds(5));
        ensureOk(resp, "长轮询");
        if (resp.statusCode() == 204 || resp.body() == null || resp.body().trim().isEmpty()) return null;
        JsonNode node = read(resp.body(), JsonNode.class);
        Map<String, String> env = new TreeMap<>();
        if (node.has("env") && node.get("env").isObject()) {
            Iterator<Map.Entry<String, JsonNode>> fields = node.get("env").fields();
            while (fields.hasNext()) {
                Map.Entry<String, JsonNode> entry = fields.next();
                env.put(entry.getKey(), entry.getValue().asText());
            }
        }
        return new JobPayload(
                node.path("jobId").asText(),
                node.path("image").asText(),
                node.path("maxRuntimeSec").asLong(0),
                env,
                node.path("jobFile"),
                parseExtraHosts(node.get("extraHosts")));
    }

    /** 解析平台下发的 extraHosts（字符串数组，元素为 域名:IP）；缺失或非数组按空列表处理（兼容老版本平台） */
    private static java.util.List<String> parseExtraHosts(JsonNode extraHosts) {
        java.util.List<String> out = new java.util.ArrayList<>();
        if (extraHosts == null || !extraHosts.isArray()) return out;
        for (JsonNode item : extraHosts) {
            if (item != null && item.isTextual()) {
                String text = item.asText().trim();
                if (!text.isEmpty()) out.add(text);
            }
        }
        return out;
    }

    @Override
    public void reportEvent(String jobId, JobEvent event) {
        HttpResponse<String> resp = post("/jobs/" + jobId + "/events", event, Duration.ofSeconds(10));
        ensureOk(resp, "作业事件上报");
    }

    private HttpResponse<String> post(String path, Object body, Duration timeout) {
        HttpRequest.BodyPublisher publisher = body == null
                ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(toJson(body), java.nio.charset.StandardCharsets.UTF_8);
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(baseUrl + BASE_PATH + path))
                .timeout(timeout)
                .header("Content-Type", "application/json")
                .header(TOKEN_HEADER, token)
                .POST(publisher)
                .build();
        try {
            return http.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (IOException e) {
            throw new PlatformException("平台请求失败: " + path + " (" + e.getMessage() + ")", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new PlatformException("平台请求被中断: " + path, e);
        }
    }

    private static void ensureOk(HttpResponse<String> resp, String action) {
        if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
            String body = resp.body() == null ? "" : resp.body();
            throw new PlatformException(action + "失败: HTTP " + resp.statusCode() + " " + body.substring(0, Math.min(200, body.length())));
        }
    }

    private String toJson(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (IOException e) {
            throw new PlatformException("请求体序列化失败", e);
        }
    }

    private <T> T read(String body, Class<T> type) {
        try {
            return json.readValue(body, type);
        } catch (IOException e) {
            throw new PlatformException("平台响应解析失败", e);
        }
    }
}
