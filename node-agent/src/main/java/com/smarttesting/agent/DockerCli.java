package com.smarttesting.agent;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;

/**
 * 通过 Docker 命令行操作容器。所有命令以参数列表传给 ProcessBuilder，不经过 shell；
 * 作业 ID 在进入命令行前已做字符校验。
 */
public final class DockerCli implements Docker {

    public static final String JOB_LABEL = "stp.job.id";
    public static final String CONTAINER_PREFIX = "stp-job-";

    private static final long RUN_TIMEOUT_SEC = 120;

    @Override
    public String version() {
        return exec(Arrays.asList("docker", "version", "--format", "{{.Server.Version}}"));
    }

    @Override
    public String run(List<String> args) {
        return exec(args);
    }

    @Override
    public boolean isRunning(String container) {
        return "true".equals(exec(Arrays.asList("docker", "inspect", "--format", "{{.State.Running}}", container)).trim());
    }

    @Override
    public int exitCode(String container) {
        return Integer.parseInt(exec(Arrays.asList("docker", "inspect", "--format", "{{.State.ExitCode}}", container)).trim());
    }

    @Override
    public String logsTail(String container, int lines) {
        return exec(Arrays.asList("docker", "logs", "--tail", String.valueOf(lines), container));
    }

    @Override
    public void stop(String container) {
        exec(Arrays.asList("docker", "stop", container));
    }

    @Override
    public void remove(String container) {
        exec(Arrays.asList("docker", "rm", "-f", container));
    }

    /**
     * 列出带作业标签的容器的命令（不含 docker 前缀）。每行输出"容器名|状态"。
     * 不在模板里取标签值：Go 模板的字符串只认双引号，而 Windows 下传参时双引号会被吞掉；
     * 作业 ID 从容器名（stp-job-<作业ID>）解析。
     */
    static List<String> labeledListArgs() {
        return Arrays.asList("ps", "-a", "--filter", "label=" + JOB_LABEL, "--format", "{{.Names}}|{{.State}}");
    }

    /** 从容器名解析作业 ID；不是作业容器命名时返回 null */
    static String jobIdOf(String containerName) {
        if (containerName == null || !containerName.startsWith(CONTAINER_PREFIX)) return null;
        String jobId = containerName.substring(CONTAINER_PREFIX.length());
        return jobId.matches("[A-Za-z0-9_-]{1,128}") ? jobId : null;
    }

    @Override
    public List<String> listLabeled() {
        return exec(runCommand(labeledListArgs()), 60);
    }

    @Override
    public List<String> listImages() {
        List<String> out = new ArrayList<>();
        for (String line : exec(Arrays.asList("docker", "images", "--format", "{{.Repository}}:{{.Tag}}"), 60)) {
            if (!line.trim().isEmpty() && !line.contains("<none>")) out.add(line.trim());
        }
        return out;
    }

    /** 构造作业容器的 docker run 参数（不含开头的 docker） */
    public static List<String> buildRunArgs(Config config, String jobId, String hostJobDir, String image, Map<String, String> env) {
        requireValidJobId(jobId);
        List<String> args = new ArrayList<>();
        args.add("run");
        args.add("-d");
        // 节点不拉取镜像：本地没有配置的镜像时让 docker run 直接失败并上报 START_FAILED
        args.add("--pull");
        args.add("never");
        args.add("--name");
        args.add(containerName(jobId));
        args.add("--label");
        args.add(JOB_LABEL + "=" + jobId);
        args.add("--memory");
        args.add(config.memoryLimit);
        args.add("--cpus");
        args.add(config.cpuLimit);
        args.add("--pids-limit");
        args.add("512");
        args.add("--cap-drop");
        args.add("ALL");
        args.add("--security-opt");
        args.add("no-new-privileges");
        args.add("--network");
        args.add("bridge");
        args.add("--shm-size");
        args.add(config.shmSize);
        // z：给作业目录打 SELinux 标签；未启用 SELinux 的主机上会被忽略
        args.add("-v");
        args.add(hostJobDir + ":/stp/job:ro,z");
        // 环境变量逐项传递，值原样透传，不做任何拼接
        for (Map.Entry<String, String> entry : new TreeMap<>(env).entrySet()) {
            args.add("-e");
            args.add(entry.getKey() + "=" + entry.getValue());
        }
        args.add("-e");
        args.add("CHROMIUM_SANDBOX=false");
        args.add("-e");
        args.add("STP_JOB_DIR=/stp/job");
        args.add(image);
        args.add("npm");
        args.add("run");
        args.add("job");
        return args;
    }

    public static String containerName(String jobId) {
        return CONTAINER_PREFIX + jobId;
    }

    public static void requireValidJobId(String jobId) {
        if (jobId == null || !jobId.matches("[A-Za-z0-9_-]{1,128}")) {
            throw new IllegalArgumentException("非法作业 ID: " + jobId);
        }
    }

    /** 作业容器的 docker 命令前缀：docker run <args> */
    public static List<String> runCommand(List<String> args) {
        List<String> command = new ArrayList<>();
        command.add("docker");
        command.addAll(args);
        return command;
    }

    private static String exec(List<String> command) {
        return String.join("\n", exec(command, RUN_TIMEOUT_SEC));
    }

    private static List<String> exec(List<String> command, long timeoutSec) {
        Process process;
        try {
            process = new ProcessBuilder(command).redirectErrorStream(true).start();
        } catch (IOException e) {
            throw new DockerException("无法启动 docker 命令: " + e.getMessage(), e);
        }
        List<String> lines = new ArrayList<>();
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                lines.add(line);
            }
            if (!process.waitFor(timeoutSec, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                throw new DockerException("docker 命令超时: " + String.join(" ", command));
            }
        } catch (IOException | InterruptedException e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            throw new DockerException("docker 命令执行失败: " + e.getMessage(), e);
        }
        int code = process.exitValue();
        // docker stop 对已退出的容器返回非 0，属于正常情况，由调用方决定是否忽略
        if (code != 0 && !command.contains("stop")) {
            throw new DockerException("docker 命令返回 " + code + ": " + command.get(1) + " " + String.join("\n", lines));
        }
        return lines;
    }
}
