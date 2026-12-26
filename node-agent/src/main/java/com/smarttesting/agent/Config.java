package com.smarttesting.agent;

import java.nio.file.Path;
import java.nio.file.Paths;

/** agent 运行配置，全部来自环境变量 */
public final class Config {
    public final String platformUrl;
    public final String nodeToken;
    /** agent 写作业文件的目录（容器内固定挂载为 /stp-jobs） */
    public final Path jobsDir;
    /** 传给 Docker 的宿主机路径；Windows 的 Docker Desktop 上与 jobsDir 不同 */
    public final Path jobsHostDir;
    public final String nodeName;
    public final int maxConcurrent;
    public final String memoryLimit;
    public final String cpuLimit;
    public final String shmSize;
    public final int heartbeatIntervalMs;
    public final int monitorIntervalMs;
    /** 长轮询最长挂起时间（毫秒），应小于平台的 25 秒 */
    public final int pollTimeoutMs;

    Config(String platformUrl, String nodeToken, Path jobsDir, Path jobsHostDir, String nodeName,
                   int maxConcurrent, String memoryLimit, String cpuLimit, String shmSize,
                   int heartbeatIntervalMs, int monitorIntervalMs, int pollTimeoutMs) {
        this.platformUrl = platformUrl;
        this.nodeToken = nodeToken;
        this.jobsDir = jobsDir;
        this.jobsHostDir = jobsHostDir;
        this.nodeName = nodeName;
        this.maxConcurrent = maxConcurrent;
        this.memoryLimit = memoryLimit;
        this.cpuLimit = cpuLimit;
        this.shmSize = shmSize;
        this.heartbeatIntervalMs = heartbeatIntervalMs;
        this.monitorIntervalMs = monitorIntervalMs;
        this.pollTimeoutMs = pollTimeoutMs;
    }

    public static Config fromEnv() {
        String platformUrl = require("STP_PLATFORM_URL", "平台地址（容器内可达）");
        String token = require("STP_NODE_TOKEN", "节点凭证");
        String jobsDirName = env("STP_JOBS_DIR", "/stp-jobs");
        Path jobsDir = Paths.get(jobsDirName);
        Path jobsHostDir = Paths.get(env("STP_JOBS_HOST_DIR", jobsDirName));
        String hostName = System.getenv("HOSTNAME");
        return new Config(
                platformUrl.replaceAll("/+$", ""),
                token,
                jobsDir,
                jobsHostDir,
                env("STP_NODE_NAME", hostName == null || hostName.isEmpty() ? "node" : hostName),
                intValue("STP_MAX_CONCURRENT", 2, 1),
                env("STP_MEMORY_LIMIT", "2g"),
                env("STP_CPU_LIMIT", "2"),
                env("STP_SHM_SIZE", "1g"),
                intValue("STP_HEARTBEAT_INTERVAL_MS", 10_000, 1000),
                intValue("STP_MONITOR_INTERVAL_MS", 2_000, 500),
                intValue("STP_POLL_TIMEOUT_MS", 30_000, 1000));
    }

    private static String env(String name, String def) {
        String value = System.getenv(name);
        return value == null || value.trim().isEmpty() ? def : value.trim();
    }

    private static String require(String name, String description) {
        String value = System.getenv(name);
        if (value == null || value.trim().isEmpty()) {
            throw new IllegalArgumentException("缺少环境变量 " + name + "（" + description + "）");
        }
        return value.trim();
    }

    private static int intValue(String name, int def, int min) {
        try {
            return Math.max(min, Integer.parseInt(env(name, String.valueOf(def))));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("环境变量 " + name + " 不是整数");
        }
    }
}
