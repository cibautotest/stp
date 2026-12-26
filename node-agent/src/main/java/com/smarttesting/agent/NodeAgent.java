package com.smarttesting.agent;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * agent 状态机：三个并发循环（心跳、长轮询、监视）。
 *
 *   领到作业 → 预占并发位 → 写 job.json → docker run ─失败→ START_FAILED（释放并发位）
 *                                                        │
 *                                                   STARTED（纳入监视）
 *   监视循环：每轮检查容器；运行时长超过上限或收到取消 → docker stop；
 *            容器退出 → 采集退出码与日志尾部 → EXITED → 删除容器与作业目录 → 释放并发位
 */
public final class NodeAgent {

    public static final String AGENT_VERSION = "1.0.0";
    private static final int LOGS_TAIL_LINES = 200;

    private static final Logger log = LoggerFactory.getLogger(NodeAgent.class);

    /** 被监视的作业容器 */
    static final class TrackedJob {
        final String jobId;
        final String startedAt;
        final long maxRuntimeSec;
        volatile boolean cancelRequested;

        TrackedJob(String jobId, String startedAt, long maxRuntimeSec) {
            this.jobId = jobId;
            this.startedAt = startedAt;
            this.maxRuntimeSec = maxRuntimeSec;
        }
    }

    private final Config config;
    private final Docker docker;
    private final Platform platform;
    private final JobStore jobStore;
    private final Map<String, TrackedJob> tracked = new ConcurrentHashMap<>();
    private final Semaphore slots;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final List<Thread> threads = new ArrayList<>();
    private volatile Boolean hostGatewaySupported;

    public NodeAgent(Config config, Docker docker, Platform platform, JobStore jobStore) {
        this.config = config;
        this.docker = docker;
        this.platform = platform;
        this.jobStore = jobStore;
        this.slots = new Semaphore(config.maxConcurrent);
    }

    /** 是否有空余并发位（有则预占一个，供长轮询使用） */
    boolean tryReserveSlot() {
        return slots.tryAcquire();
    }

    void releaseSlot() {
        slots.release();
    }

    /** 当前被监视的作业数 */
    public int runningJobs() {
        return tracked.size();
    }

    /** 启动三个循环 */
    public void start() {
        if (!running.compareAndSet(false, true)) return;
        reclaimContainers();
        threads.add(thread("heartbeat", this::heartbeatLoop));
        threads.add(thread("poll", this::pollLoop));
        threads.add(thread("monitor", this::monitorLoop));
    }

    public void stop() {
        running.set(false);
        for (Thread thread : threads) thread.interrupt();
    }

    private Thread thread(String name, Runnable target) {
        Thread thread = new Thread(target, "agent-" + name);
        thread.setDaemon(true);
        thread.start();
        return thread;
    }

    // ── 心跳 ──

    void heartbeatLoop() {
        String dockerVersion = safeDockerVersion();
        while (running.get()) {
            try {
                Platform.Heartbeat request = new Platform.Heartbeat();
                request.name = config.nodeName;
                request.agentVersion = AGENT_VERSION;
                request.dockerVersion = dockerVersion;
                request.capacity.maxConcurrent = config.maxConcurrent;
                request.capacity.cpuCores = Runtime.getRuntime().availableProcessors();
                request.capacity.memoryMb = (int) totalMemoryMb();
                request.runningJobIds = new ArrayList<>(tracked.keySet());
                request.images = safeLocalImages();

                Platform.HeartbeatResponse response = platform.heartbeat(request);
                requestCancel(response.cancelJobIds);
            } catch (RuntimeException e) {
                // 心跳失败不影响正在运行的容器，下一周期重试
                log.warn("心跳失败，{} ms 后重试: {}", config.heartbeatIntervalMs, e.getMessage());
            }
            sleep(config.heartbeatIntervalMs);
        }
    }

    /** 平台要求取消的作业：标记后由监视循环停止容器 */
    void requestCancel(List<String> cancelJobIds) {
        if (cancelJobIds == null) return;
        for (String jobId : cancelJobIds) {
            TrackedJob job = tracked.get(jobId);
            if (job != null) {
                job.cancelRequested = true;
                log.info("收到取消指令: jobId={}", jobId);
            }
        }
    }

    /** 上报本地镜像列表（仅用于平台展示）；读取失败时上报空列表，不影响心跳 */
    private List<String> safeLocalImages() {
        try {
            return docker.listImages();
        } catch (RuntimeException e) {
            return new ArrayList<>();
        }
    }

    // ── 长轮询 ──

    void pollLoop() {
        long backoffMs = 1000;
        while (running.get()) {
            if (!tryReserveSlot()) {
                sleep(500);
                continue;
            }
            JobPayload job;
            try {
                job = platform.poll();
                backoffMs = 1000;
            } catch (PlatformException e) {
                // 非 2xx 或网络错误：按无作业处理并退避
                releaseSlot();
                log.warn("长轮询失败，{} ms 后重试: {}", backoffMs, e.getMessage());
                sleep(backoffMs);
                backoffMs = Math.min(backoffMs * 2, 30_000);
                continue;
            }
            if (job == null) {
                releaseSlot();
                continue;
            }
            accept(job);
        }
    }

    /** 处理领到的作业（并发位已预占）；失败时上报 START_FAILED 并释放并发位 */
    void accept(JobPayload job) {
        try {
            DockerCli.requireValidJobId(job.jobId);
            jobStore.write(job);
            Map<String, String> env = rewritePlatformUrls(job.env, config.platformUrl);
            List<String> extraHosts = DockerCli.sanitizeExtraHosts(job.extraHosts);
            if (job.extraHosts != null && extraHosts.size() < job.extraHosts.size()) {
                log.warn("作业 extraHosts 含非法条目已忽略: jobId={}, total={}, valid={}",
                        job.jobId, job.extraHosts.size(), extraHosts.size());
            }
            docker.run(DockerCli.runCommand(DockerCli.buildRunArgs(
                    config, job.jobId, jobStore.hostDirFor(job.jobId).toString(), job.image, env, hostGatewaySupported(), extraHosts)));
        } catch (IllegalArgumentException | IOException | DockerException e) {
            releaseSlot();
            log.warn("作业启动失败: jobId={}, error={}", job.jobId, e.getMessage());
            jobStore.delete(job.jobId);
            reportQuietly(job.jobId, JobEvent.startFailed(e.getMessage()));
            return;
        }
        String startedAt = Instant.now().toString();
        tracked.put(job.jobId, new TrackedJob(job.jobId, startedAt, job.maxRuntimeSec));
        log.info("作业已启动: jobId={}, image={}", job.jobId, job.image);
        reportQuietly(job.jobId, JobEvent.started(startedAt));
    }

    /**
     * Docker 守护进程是否支持 --add-host host-gateway（需 20.10+）；节点运行期间版本不变，只探测一次。
     * 老版本不支持时省略该参数，避免 docker run 报 invalid ip address in add-host。
     */
    private boolean hostGatewaySupported() {
        Boolean value = hostGatewaySupported;
        if (value == null) {
            value = DockerCli.supportsHostGateway(docker);
            if (!value) {
                log.warn("Docker 版本不支持 host-gateway（需 20.10+，当前版本: {}），作业容器不注入 host.docker.internal 映射；平台回调地址已重写为 STP_PLATFORM_URL",
                        safeDockerVersion());
            }
            hostGatewaySupported = value;
        }
        return value;
    }

    /**
     * 作业容器的平台回调地址：平台默认按 {@code host.docker.internal} 下发（Windows Docker Desktop 可解析，
     * Linux 默认不可解析）。agent 的 {@code STP_PLATFORM_URL} 是节点上已验证可达的平台地址，
     * 这里把环境变量中以平台 base 开头的 URL 统一重写为 agent 的平台地址，覆盖所有 PLATFORM_* 回调/上报地址。
     */
    static Map<String, String> rewritePlatformUrls(Map<String, String> env, String platformUrl) {
        Map<String, String> result = new java.util.LinkedHashMap<>(env == null ? java.util.Collections.emptyMap() : env);
        String target = stripTrailingSlash(platformUrl);
        if (target.isEmpty()) return result;
        String source = stripTrailingSlash(result.get("PLATFORM_BASE_URL"));
        if (source.isEmpty()) {
            for (Map.Entry<String, String> entry : result.entrySet()) {
                if (!entry.getKey().startsWith("PLATFORM_")) continue;
                String origin = urlOrigin(entry.getValue());
                if (!origin.isEmpty()) {
                    source = origin;
                    break;
                }
            }
        }
        if (source.isEmpty()) return result;
        for (Map.Entry<String, String> entry : result.entrySet()) {
            if (!entry.getKey().startsWith("PLATFORM_")) continue;
            String value = entry.getValue();
            if (value == null) continue;
            if (value.equals(source)) {
                entry.setValue(target);
            } else if (value.startsWith(source + "/")) {
                entry.setValue(target + value.substring(source.length()));
            }
        }
        result.put("PLATFORM_BASE_URL", target);
        return result;
    }

    private static String stripTrailingSlash(String url) {
        return url == null ? "" : url.trim().replaceAll("/+$", "");
    }

    /** 提取 URL 的 scheme://authority；不是绝对 http(s) URL 时返回空串 */
    private static String urlOrigin(String url) {
        if (url == null) return "";
        String value = url.trim();
        if (!value.startsWith("http://") && !value.startsWith("https://")) return "";
        int schemeEnd = value.indexOf("://") + 3;
        int pathStart = value.indexOf('/', schemeEnd);
        return pathStart < 0 ? value : value.substring(0, pathStart);
    }

    // ── 监视 ──

    void monitorLoop() {
        while (running.get()) {
            try {
                monitorOnce();
            } catch (RuntimeException e) {
                log.warn("监视循环异常: {}", e.getMessage());
            }
            sleep(config.monitorIntervalMs);
        }
    }

    /** 检查所有被监视的容器；容器退出时上报并清理 */
    void monitorOnce() {
        Instant now = Instant.now();
        for (TrackedJob job : tracked.values()) {
            String container = DockerCli.containerName(job.jobId);
            boolean timedOut = job.maxRuntimeSec > 0
                    && now.isAfter(Instant.parse(job.startedAt).plusSeconds(job.maxRuntimeSec));
            if (job.cancelRequested || timedOut) {
                try {
                    docker.stop(container);
                } catch (DockerException e) {
                    log.debug("停止容器返回错误（可能已退出）: {}", e.getMessage());
                }
            }
            if (!docker.isRunning(container)) {
                finish(job, container, timedOut && !job.cancelRequested);
            }
        }
    }

    private void finish(TrackedJob job, String container, boolean timedOut) {
        Integer exitCode = null;
        String logsTail = "";
        try {
            exitCode = docker.exitCode(container);
            logsTail = docker.logsTail(container, LOGS_TAIL_LINES);
        } catch (DockerException e) {
            log.debug("采集容器退出信息失败: {}", e.getMessage());
        }
        try {
            docker.remove(container);
        } catch (DockerException e) {
            log.debug("删除容器失败: {}", e.getMessage());
        }
        jobStore.delete(job.jobId);
        tracked.remove(job.jobId);
        releaseSlot();
        log.info("作业已结束: jobId={}, exitCode={}, cancelled={}, timedOut={}",
                job.jobId, exitCode, job.cancelRequested, timedOut);
        reportQuietly(job.jobId, JobEvent.exited(exitCode, job.startedAt, job.cancelRequested, timedOut, logsTail));
    }

    // ── 重启后的重新认领 ──

    /** 启动时按标签找回运行中的作业容器；已退出的带标签容器直接清理 */
    void reclaimContainers() {
        try {
            for (String line : docker.listLabeled()) {
                String[] parts = line.split("\\|");
                if (parts.length < 2) continue;
                String jobId = DockerCli.jobIdOf(parts[0].trim());
                String state = parts[1].trim().toUpperCase();
                if (jobId == null) continue;
                String container = DockerCli.containerName(jobId);
                if (state.startsWith("RUNNING") || state.equals("UP")) {
                    // 运行时长上限未知（来自平台），按不限时处理，由平台的取消指令收口
                    slots.tryAcquire();
                    track(new TrackedJob(jobId, Instant.now().toString(), 0));
                    log.info("重新认领运行中的作业: jobId={}", jobId);
                } else {
                    docker.remove(container);
                    jobStore.delete(jobId);
                }
            }
        } catch (RuntimeException e) {
            log.warn("重新认领作业容器失败: {}", e.getMessage());
        }
    }

    /** 把一个作业容器纳入监视（启动作业与重启认领共用） */
    void track(TrackedJob job) {
        tracked.put(job.jobId, job);
    }

    private void reportQuietly(String jobId, JobEvent event) {
        try {
            platform.reportEvent(jobId, event);
        } catch (RuntimeException e) {
            log.error("作业事件上报失败（平台对账兜底）: jobId={}, type={}, error={}", jobId, event.type, e.getMessage());
        }
    }

    private String safeDockerVersion() {
        try {
            return docker.version();
        } catch (RuntimeException e) {
            return "unknown";
        }
    }

    private static long totalMemoryMb() {
        try {
            for (String line : java.nio.file.Files.readAllLines(java.nio.file.Paths.get("/proc/meminfo"))) {
                if (line.startsWith("MemTotal")) {
                    String[] parts = line.split("\\s+");
                    return Long.parseLong(parts[1]) / 1024;
                }
            }
        } catch (Exception ignore) {
            // 非 Linux 或读取失败
        }
        return Runtime.getRuntime().maxMemory() / (1024 * 1024);
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
