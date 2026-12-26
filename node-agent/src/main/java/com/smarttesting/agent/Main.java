package com.smarttesting.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.time.Duration;

/** 入口：默认常驻模式；`run-job` 为一次性模式（联调与排障用） */
public final class Main {

    private static final Logger log = LoggerFactory.getLogger(Main.class);

    public static void main(String[] args) throws Exception {
        ObjectMapper json = new ObjectMapper();
        if (args.length > 0 && "run-job".equals(args[0])) {
            System.exit(runJob(args, json));
        }
        serve(json);
    }

    /** 常驻模式：心跳、长轮询领作业、监视容器 */
    static void serve(ObjectMapper json) throws Exception {
        Config config = Config.fromEnv();
        JobStore jobStore = new JobStore(config.jobsDir, config.jobsHostDir, json);
        jobStore.ensureWritable();
        Docker docker = new DockerCli();
        Platform platform = new PlatformClient(config.platformUrl, config.nodeToken,
                Duration.ofMillis(config.pollTimeoutMs), json);

        log.info("agent 启动: node={}, jobsDir={}, jobsHostDir={}, maxConcurrent={}, docker={}",
                config.nodeName, config.jobsDir, config.jobsHostDir, config.maxConcurrent, safeVersion(docker));
        NodeAgent agent = new NodeAgent(config, docker, platform, jobStore);
        agent.start();
        Thread.currentThread().join();
    }

    /** 一次性模式：run-job --job-file <路径> --image <镜像> [--env <KEY=VALUE 文件>]；跑完后打印退出码与日志尾部 */
    static int runJob(String[] args, ObjectMapper json) throws Exception {
        String jobFile = argValue(args, "--job-file");
        String image = argValue(args, "--image");
        String envFile = argValue(args, "--env");
        if (jobFile == null || image == null) {
            System.err.println("用法: run-job --job-file <路径> --image <镜像> [--env <KEY=VALUE 文件>]");
            return 2;
        }
        JsonNode content = json.readTree(Files.readAllBytes(Paths.get(jobFile)));
        String jobId = content.path("jobId").asText();
        DockerCli.requireValidJobId(jobId);

        Config config = Config.fromEnv();
        JobStore jobStore = new JobStore(config.jobsDir, config.jobsHostDir, json);
        jobStore.ensureWritable();
        jobStore.write(new JobPayload(jobId, image, 0, readEnvFile(envFile), content));
        Docker docker = new DockerCli();
        docker.run(DockerCli.runCommand(DockerCli.buildRunArgs(config, jobId,
                jobStore.hostDirFor(jobId).toString(), image, readEnvFile(envFile),
                DockerCli.supportsHostGateway(docker), java.util.Collections.emptyList())));

        String container = DockerCli.containerName(jobId);
        while (docker.isRunning(container)) {
            Thread.sleep(2000);
        }
        int exitCode = docker.exitCode(container);
        String logsTail = docker.logsTail(container, 200);
        docker.remove(container);
        jobStore.delete(jobId);
        System.out.println("退出码: " + exitCode);
        System.out.println("日志尾部:");
        System.out.println(logsTail);
        return exitCode;
    }

    /** 读取 KEY=VALUE 形式的环境变量文件（每行一条，# 开头为注释）；文件未提供时返回空表 */
    static java.util.Map<String, String> readEnvFile(String envFile) throws java.io.IOException {
        java.util.Map<String, String> env = new java.util.TreeMap<>();
        if (envFile == null) return env;
        for (String line : Files.readAllLines(Paths.get(envFile), StandardCharsets.UTF_8)) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) continue;
            int eq = trimmed.indexOf('=');
            if (eq > 0) env.put(trimmed.substring(0, eq).trim(), trimmed.substring(eq + 1).trim());
        }
        return env;
    }

    private static String argValue(String[] args, String name) {
        for (int i = 1; i < args.length - 1; i++) {
            if (name.equals(args[i])) return args[i + 1];
        }
        return null;
    }

    private static String safeVersion(Docker docker) {
        try {
            return docker.version();
        } catch (RuntimeException e) {
            return "unknown (" + e.getMessage() + ")";
        }
    }

    private Main() {
    }
}
