package com.smarttesting.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 平台客户端单测：用 JDK 自带的 HttpServer 起本地假服务，校验请求路径、请求头与请求体 */
class PlatformClientTest {

    HttpServer server;
    final List<String> hits = new ArrayList<>();
    final List<String> bodies = new ArrayList<>();
    volatile int pollStatus = 204;
    volatile String pollBody = "";
    ObjectMapper json = new ObjectMapper();
    PlatformClient client;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/platform/internal/nodes/", exchange -> {
            hits.add(exchange.getRequestMethod() + " " + exchange.getRequestURI().getPath()
                    + " token=" + exchange.getRequestHeaders().getFirst("X-Node-Token"));
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            bodies.add(body);
            byte[] out;
            int status = 200;
            if (exchange.getRequestURI().getPath().endsWith("/poll")) {
                status = pollStatus;
                out = pollBody.getBytes(StandardCharsets.UTF_8);
            } else {
                out = "{\"nodeId\":\"n1\",\"cancelJobIds\":[]}".getBytes(StandardCharsets.UTF_8);
            }
            if (status == 204) {
                exchange.sendResponseHeaders(204, -1);
            } else {
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(status, out.length);
                try (OutputStream os = exchange.getResponseBody()) { os.write(out); }
            }
            exchange.close();
        });
        server.start();
        client = new PlatformClient("http://127.0.0.1:" + server.getAddress().getPort() + "/", "secret-token",
                Duration.ofSeconds(2), json);
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    @DisplayName("心跳：POST 到约定路径，带 X-Node-Token，请求体包含容量、运行中作业与镜像")
    void heartbeat() {
        Platform.Heartbeat request = new Platform.Heartbeat();
        request.name = "node-a";
        request.agentVersion = "1.0.0";
        request.capacity.maxConcurrent = 3;
        request.runningJobIds.add("job-1");
        request.images.add("stp/execute:1.0.0");

        Platform.HeartbeatResponse response = client.heartbeat(request);

        assertThat(response.nodeId).isEqualTo("n1");
        assertThat(response.cancelJobIds).isEmpty();
        assertThat(hits.get(0)).isEqualTo("POST /api/platform/internal/nodes/heartbeat token=secret-token");
        assertThat(bodies.get(0)).contains("\"name\":\"node-a\"").contains("\"maxConcurrent\":3")
                .contains("\"runningJobIds\":[\"job-1\"]").contains("\"images\":[\"stp/execute:1.0.0\"]");
    }

    @Test
    @DisplayName("长轮询：204 表示无作业；返回载荷时解析 jobId、镜像、时长与环境变量")
    void poll() throws IOException {
        assertThat(client.poll()).isNull();

        pollStatus = 200;
        com.fasterxml.jackson.databind.node.ObjectNode pollJson = json.createObjectNode();
        pollJson.put("jobId", "job-1").put("image", "stp/execute:1.0.0").put("maxRuntimeSec", 600);
        pollJson.set("env", json.createObjectNode().put("PLATFORM_BASE_URL", "http://host.docker.internal:8081"));
        pollJson.set("extraHosts", json.createArrayNode().add("test.example.com:10.1.2.3").add("api.example.com:10.1.2.4"));
        pollBody = json.writeValueAsString(pollJson);
        JobPayload job = client.poll();

        assertThat(job.jobId).isEqualTo("job-1");
        assertThat(job.image).isEqualTo("stp/execute:1.0.0");
        assertThat(job.maxRuntimeSec).isEqualTo(600L);
        assertThat(job.env).containsEntry("PLATFORM_BASE_URL", "http://host.docker.internal:8081");
        assertThat(job.extraHosts).containsExactly("test.example.com:10.1.2.3", "api.example.com:10.1.2.4");
        assertThat(hits.get(1)).isEqualTo("POST /api/platform/internal/nodes/poll token=secret-token");

        // 老版本平台不下发 extraHosts：按空列表处理
        pollBody = json.writeValueAsString(json.createObjectNode()
                .put("jobId", "job-2").put("image", "stp/execute:1.0.0").put("maxRuntimeSec", 600));
        assertThat(client.poll().extraHosts).isEmpty();
    }

    @Test
    @DisplayName("事件上报：POST 到 /jobs/{jobId}/events，请求体为事件内容")
    void reportEvent() {
        client.reportEvent("job-1", JobEvent.startFailed("no such image"));

        assertThat(hits.get(0)).isEqualTo("POST /api/platform/internal/nodes/jobs/job-1/events token=secret-token");
        assertThat(bodies.get(0)).contains("\"type\":\"START_FAILED\"").contains("no such image");
    }

    @Test
    @DisplayName("长轮询返回非 2xx：抛出异常，由调用方退避")
    void pollNon2xx() {
        pollStatus = 401;

        assertThatThrownBy(() -> client.poll()).isInstanceOf(PlatformException.class).hasMessageContaining("401");
    }
}
