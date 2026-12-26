package com.smarttesting.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedList;
import java.util.List;
import java.util.Queue;

import static org.assertj.core.api.Assertions.assertThat;

/** 状态机单测：注入假的 Docker 与假的平台客户端，不依赖真实 Docker */
class NodeAgentTest {

    @TempDir
    Path dir;

    FakeDocker docker;
    FakePlatform platform;
    NodeAgent agent;

    @BeforeEach
    void setUp() {
        docker = new FakeDocker();
        platform = new FakePlatform();
        Config config = new Config("http://p", "t", dir, dir, "node", 2, "2g", "2", "1g",
                10_000, 5_000, 30_000);
        agent = new NodeAgent(config, docker, platform, new JobStore(dir, dir, new ObjectMapper()));
    }

    private static JobPayload job(String jobId, long maxRuntimeSec) {
        return new JobPayload(jobId, "img", maxRuntimeSec, Collections.singletonMap("K", "V"), JsonNodeFactory.instance.objectNode());
    }

    private List<String> eventTypes() {
        List<String> types = new ArrayList<>();
        for (FakePlatform.Event e : platform.events) types.add(e.type);
        return types;
    }

    @Test
    @DisplayName("领到作业：写作业文件、启动容器、上报 STARTED，并占用并发位")
    void acceptsJob() throws Exception {
        assertThat(agent.tryReserveSlot()).isTrue();

        agent.accept(job("job-1", 600));

        assertThat(docker.running).containsKey("stp-job-job-1");
        assertThat(dir.resolve("job-1").resolve("job.json")).exists();
        assertThat(eventTypes()).containsExactly("STARTED");
        assertThat(agent.runningJobs()).isEqualTo(1);
        // 并发位 2：作业占 1 个，还剩 1 个；再占一个后没有余量
        assertThat(agent.tryReserveSlot()).isTrue();
        assertThat(agent.tryReserveSlot()).isFalse();
    }

    @Test
    @DisplayName("作业 ID 非法：拒绝并上报 START_FAILED，不占用并发位")
    void rejectsInvalidJobId() {
        assertThat(agent.tryReserveSlot()).isTrue();

        agent.accept(job("a/b", 600));

        assertThat(eventTypes()).containsExactly("START_FAILED");
        assertThat(docker.running).isEmpty();
        assertThat(agent.tryReserveSlot()).isTrue();
    }

    @Test
    @DisplayName("docker run 失败：上报 START_FAILED 并释放并发位")
    void reportsStartFailed() {
        docker.runFailure = new DockerException("no such image");
        assertThat(agent.tryReserveSlot()).isTrue();

        agent.accept(job("job-1", 600));

        assertThat(eventTypes()).containsExactly("START_FAILED");
        assertThat(platform.events.get(0).error).contains("no such image");
        assertThat(dir.resolve("job-1")).doesNotExist();
        assertThat(agent.tryReserveSlot()).isTrue();
        assertThat(agent.tryReserveSlot()).isTrue();
    }

    @Test
    @DisplayName("容器退出：采集退出码与日志尾部，上报 EXITED，清理容器与作业目录，释放并发位")
    void reportsExited() {
        agent.accept(job("job-1", 600));
        docker.exitCodes.put("stp-job-job-1", 0);
        docker.running.put("stp-job-job-1", false);

        agent.monitorOnce();

        FakePlatform.Event event = platform.events.get(1);
        assertThat(event.type).isEqualTo("EXITED");
        assertThat(event.exitCode).isEqualTo(0);
        assertThat(event.logsTail).isEqualTo("logs of stp-job-job-1");
        assertThat(event.cancelled).isFalse();
        assertThat(docker.removed).containsExactly("stp-job-job-1");
        assertThat(dir.resolve("job-1")).doesNotExist();
        assertThat(agent.runningJobs()).isZero();
        assertThat(agent.tryReserveSlot()).isTrue();
    }

    @Test
    @DisplayName("心跳要求取消：停止容器并上报 cancelled=true 的 EXITED")
    void cancelsOnHeartbeat() {
        agent.accept(job("job-1", 600));

        agent.requestCancel(Arrays.asList("job-1", "unknown-job"));
        agent.monitorOnce();

        assertThat(docker.stopped).containsExactly("stp-job-job-1");
        FakePlatform.Event event = platform.events.get(1);
        assertThat(event.type).isEqualTo("EXITED");
        assertThat(event.cancelled).isTrue();
        assertThat(event.timedOut).isFalse();
    }

    @Test
    @DisplayName("超过 maxRuntimeSec：停止容器并上报 timedOut=true 的 EXITED；不限时（0）的作业不会被误停")
    void timesOut() {
        // 重新认领的作业没有时长上限
        docker.running.put("stp-job-job-1", true);
        agent.track(new NodeAgent.TrackedJob("job-1", java.time.Instant.now().minusSeconds(3600).toString(), 0));
        // 一个开始于 60 秒前、上限 1 秒的作业
        docker.running.put("stp-job-job-2", true);
        agent.track(new NodeAgent.TrackedJob("job-2", java.time.Instant.now().minusSeconds(60).toString(), 1));

        agent.monitorOnce();

        assertThat(docker.stopped).containsExactly("stp-job-job-2");
        assertThat(platform.events).hasSize(1);
        assertThat(platform.events.get(0).type).isEqualTo("EXITED");
        assertThat(platform.events.get(0).timedOut).isTrue();
        assertThat(platform.events.get(0).cancelled).isFalse();
        assertThat(agent.runningJobs()).isEqualTo(1);
    }

    @Test
    @DisplayName("重启认领：运行中的带标签容器被纳入监视，已退出的被清理")
    void reclaimsOnRestart() {
        docker.labeled = Arrays.asList("stp-job-job-1|running", "stp-job-job-2|exited");

        agent.reclaimContainers();

        assertThat(agent.runningJobs()).isEqualTo(1);
        assertThat(docker.removed).containsExactly("stp-job-job-2");
    }

    @Test
    @DisplayName("作业 extraHosts：过滤非法条目后按 --add-host 传给 docker run")
    void passesExtraHostsToDockerRun() {
        JobPayload payload = new JobPayload("job-1", "img", 600, java.util.Collections.emptyMap(),
                JsonNodeFactory.instance.objectNode(),
                java.util.Arrays.asList("Test.Example.com:10.1.2.3", "localhost:10.1.2.3", "loop.example.com:127.0.0.1"));

        assertThat(agent.tryReserveSlot()).isTrue();
        agent.accept(payload);

        assertThat(docker.lastRunArgs).contains("--add-host", "test.example.com:10.1.2.3");
        assertThat(docker.lastRunArgs).doesNotContain("localhost:10.1.2.3", "loop.example.com:127.0.0.1");
    }

    @Test
    @DisplayName("作业容器环境变量：用 agent 的 STP_PLATFORM_URL 重写所有平台回调地址，其余变量原样保留")
    void rewritesPlatformUrlsForJobContainer() {
        java.util.Map<String, String> env = new java.util.LinkedHashMap<>();
        env.put("PLATFORM_BASE_URL", "http://host.docker.internal:8081");
        env.put("PLATFORM_CALLBACK_URL", "http://host.docker.internal:8081/api/platform/callback/execution-result");
        env.put("PLATFORM_STARTED_CALLBACK_URL", "http://host.docker.internal:8081/api/platform/callback/execution-started");
        env.put("PLATFORM_REPORT_UPLOAD_URL", "http://host.docker.internal:8081/api/platform/internal/reports");
        env.put("PLATFORM_REPORT_PUBLIC_BASE_URL", "http://host.docker.internal:8081/api/platform/reports/content");
        env.put("REPORT_UPLOAD_TOKEN", "token-1");
        env.put("MIDSCENE_MODEL_BASE_URL", "https://maas.example.com/compatible-mode/v1");
        JobPayload payload = new JobPayload("job-1", "img", 600, env, JsonNodeFactory.instance.objectNode());

        assertThat(agent.tryReserveSlot()).isTrue();
        agent.accept(payload);

        assertThat(docker.lastRunArgs).contains(
                "PLATFORM_BASE_URL=http://p",
                "PLATFORM_CALLBACK_URL=http://p/api/platform/callback/execution-result",
                "PLATFORM_STARTED_CALLBACK_URL=http://p/api/platform/callback/execution-started",
                "PLATFORM_REPORT_UPLOAD_URL=http://p/api/platform/internal/reports",
                "PLATFORM_REPORT_PUBLIC_BASE_URL=http://p/api/platform/reports/content",
                "REPORT_UPLOAD_TOKEN=token-1",
                "MIDSCENE_MODEL_BASE_URL=https://maas.example.com/compatible-mode/v1");
        assertThat(docker.lastRunArgs).noneMatch(arg -> arg.startsWith("PLATFORM_") && arg.contains("host.docker.internal"));
    }

    @Test
    @DisplayName("重写平台回调地址：去掉平台地址尾部斜杠，非平台地址不改动；缺 PLATFORM_BASE_URL 时从任一平台 URL 推断来源")
    void rewritePlatformUrlEdgeCases() {
        java.util.Map<String, String> env = new java.util.LinkedHashMap<>();
        env.put("PLATFORM_BASE_URL", "http://host.docker.internal:8081/");
        env.put("PLATFORM_CALLBACK_URL", "http://host.docker.internal:8081/api/platform/callback/execution-result");
        env.put("OTHER_URL", "http://host.docker.internal:8081/keep");
        java.util.Map<String, String> rewritten = NodeAgent.rewritePlatformUrls(env, "http://118.178.89.227:8081/");

        assertThat(rewritten)
                .containsEntry("PLATFORM_BASE_URL", "http://118.178.89.227:8081")
                .containsEntry("PLATFORM_CALLBACK_URL", "http://118.178.89.227:8081/api/platform/callback/execution-result")
                .containsEntry("OTHER_URL", "http://host.docker.internal:8081/keep");

        java.util.Map<String, String> withoutBase = new java.util.LinkedHashMap<>();
        withoutBase.put("PLATFORM_REPORT_UPLOAD_URL", "http://host.docker.internal:8081/api/platform/internal/reports");
        withoutBase.put("PLATFORM_BASE_URL", "");
        java.util.Map<String, String> inferred = NodeAgent.rewritePlatformUrls(withoutBase, "http://118.178.89.227:8081");
        assertThat(inferred)
                .containsEntry("PLATFORM_BASE_URL", "http://118.178.89.227:8081")
                .containsEntry("PLATFORM_REPORT_UPLOAD_URL", "http://118.178.89.227:8081/api/platform/internal/reports");
    }

    @Test
    @DisplayName("旧版 Docker（< 20.10）：不传 --add-host host-gateway，作业正常启动")
    void omitsHostGatewayOnOldDocker() {
        docker.version = "19.03.13";
        assertThat(agent.tryReserveSlot()).isTrue();

        agent.accept(job("job-1", 600));

        assertThat(eventTypes()).containsExactly("STARTED");
        assertThat(docker.lastRunArgs).doesNotContain("--add-host", "host.docker.internal:host-gateway");
    }

    @Test
    @DisplayName("新版 Docker（>= 20.10）：注入 host.docker.internal → host-gateway 映射")
    void addsHostGatewayOnNewDocker() {
        assertThat(agent.tryReserveSlot()).isTrue();

        agent.accept(job("job-1", 600));

        assertThat(docker.lastRunArgs).contains("--add-host", "host.docker.internal:host-gateway");
    }

    /** 单测用的假平台：记录心跳与事件，按队列返回作业 */
    static class FakePlatform implements Platform {
        final List<Event> events = new ArrayList<>();
        final Queue<JobPayload> jobs = new LinkedList<>();
        HeartbeatResponse heartbeatResponse = new HeartbeatResponse();

        FakePlatform() {
            heartbeatResponse.nodeId = "n1";
            heartbeatResponse.cancelJobIds = Collections.emptyList();
        }

        @Override public HeartbeatResponse heartbeat(Heartbeat request) { return heartbeatResponse; }
        @Override public JobPayload poll() { return jobs.poll(); }
        @Override public void reportEvent(String jobId, JobEvent event) {
            events.add(new Event(event.type, event.exitCode, event.error, event.logsTail,
                    Boolean.TRUE.equals(event.cancelled), Boolean.TRUE.equals(event.timedOut)));
        }

        static class Event {
            final String type;
            final Integer exitCode;
            final String error;
            final String logsTail;
            final boolean cancelled;
            final boolean timedOut;

            Event(String type, Integer exitCode, String error, String logsTail, boolean cancelled, boolean timedOut) {
                this.type = type;
                this.exitCode = exitCode;
                this.error = error;
                this.logsTail = logsTail;
                this.cancelled = cancelled;
                this.timedOut = timedOut;
            }
        }
    }

    /** 单测用的假 Docker：只记录调用，不执行命令 */
    static class FakeDocker implements Docker {
        final List<String> images = new ArrayList<>();
        final java.util.Map<String, Boolean> running = new java.util.concurrent.ConcurrentHashMap<>();
        final List<String> stopped = new ArrayList<>();
        final List<String> removed = new ArrayList<>();
        final java.util.Map<String, Integer> exitCodes = new java.util.concurrent.ConcurrentHashMap<>();
        RuntimeException runFailure;
        List<String> labeled = new ArrayList<>();
        List<String> lastRunArgs = new ArrayList<>();
        String version = "27.0.0";

        @Override public String version() { return version; }
        @Override public String run(List<String> args) {
            if (runFailure != null) throw runFailure;
            lastRunArgs = new ArrayList<>(args);
            String name = args.get(args.indexOf("--name") + 1);
            running.put(name, true);
            return name;
        }
        @Override public boolean isRunning(String container) { return running.getOrDefault(container, false); }
        @Override public int exitCode(String container) { return exitCodes.getOrDefault(container, 0); }
        @Override public String logsTail(String container, int lines) { return "logs of " + container; }
        @Override public void stop(String container) { stopped.add(container); running.put(container, false); }
        @Override public void remove(String container) { removed.add(container); running.remove(container); }
        @Override public List<String> listLabeled() { return labeled; }
        @Override public List<String> listImages() { return new ArrayList<>(images); }
    }
}
