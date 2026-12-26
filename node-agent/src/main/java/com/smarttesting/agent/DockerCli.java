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
import java.util.regex.Matcher;
import java.util.regex.Pattern;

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
        // 取消/超时停止容器：最多等待 2 秒优雅退出，随后 Docker 强制杀掉容器内全部进程（含浏览器）
        exec(Arrays.asList("docker", "stop", "-t", "2", container));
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

    /**
     * Docker 守护进程是否支持 --add-host 的 host-gateway 取值：20.10 起才支持，
     * 更早的版本会报 invalid ip address in add-host: "host-gateway"。解析不出主次版本时按不支持处理。
     */
    static boolean supportsHostGateway(String serverVersion) {
        if (serverVersion == null) return false;
        Matcher matcher = Pattern.compile("(\\d+)\\.(\\d+)").matcher(serverVersion.trim());
        if (!matcher.find()) return false;
        int major = Integer.parseInt(matcher.group(1));
        int minor = Integer.parseInt(matcher.group(2));
        return major > 20 || (major == 20 && minor >= 10);
    }

    /** 当前连接的 Docker 守护进程是否支持 host-gateway；查询版本失败时返回 false */
    public static boolean supportsHostGateway(Docker docker) {
        try {
            return supportsHostGateway(docker.version());
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** 构造作业容器的 docker run 参数（不含开头的 docker） */
    public static List<String> buildRunArgs(Config config, String jobId, String hostJobDir, String image,
                                            Map<String, String> env, boolean hostGateway, List<String> extraHosts) {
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
        if (hostGateway) {
            // Linux 上 Docker 默认不提供 host.docker.internal；映射到宿主机网关，使平台默认的
            // http://host.docker.internal:8081 作业容器可达（Windows Docker Desktop 同样支持 host-gateway）。
            // 老版本 Docker（< 20.10）不支持 host-gateway，调用方会传 false；平台回调地址已由 agent 重写为 STP_PLATFORM_URL
            args.add("--add-host");
            args.add("host.docker.internal:host-gateway");
        }
        // 环境域名解析映射：逐条 --add-host（写入容器 /etc/hosts）；防御性过滤非法条目，避免 docker run 参数错误
        for (String entry : sanitizeExtraHosts(extraHosts)) {
            args.add("--add-host");
            args.add(entry);
        }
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

    private static final Pattern HOST_LABEL = Pattern.compile("[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?");
    private static final Pattern IPV4 =
            Pattern.compile("(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)(\\.(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)){3}");

    /**
     * 防御性过滤 extraHosts（平台保存环境时已校验）：仅接受 域名:IPv4，域名统一小写；
     * 拒绝 localhost / *.localhost / host.docker.internal 与 127.0.0.0/8（容器内回环地址指向容器自身）。
     * 非法条目直接丢弃，避免 docker run 因 --add-host 参数非法而启动失败。
     */
    static List<String> sanitizeExtraHosts(List<String> extraHosts) {
        List<String> out = new ArrayList<>();
        if (extraHosts == null) return out;
        for (String raw : extraHosts) {
            if (raw == null) continue;
            int sep = raw.indexOf(':');
            // 仅 IPv4：恰好一个冒号分隔域名与 IP
            if (sep <= 0 || sep != raw.lastIndexOf(':')) continue;
            String domain = raw.substring(0, sep).trim().toLowerCase(java.util.Locale.ROOT);
            String ip = raw.substring(sep + 1).trim();
            if (!isValidHostDomain(domain) || !isValidHostIp(ip)) continue;
            out.add(domain + ":" + ip);
        }
        return out;
    }

    private static boolean isValidHostDomain(String domain) {
        if (domain.isEmpty() || domain.length() > 253) return false;
        String[] labels = domain.split("\\.", -1);
        if (labels.length < 2) return false;
        for (String label : labels) {
            if (!HOST_LABEL.matcher(label).matches()) return false;
        }
        if ("localhost".equals(domain) || domain.endsWith(".localhost")) return false;
        return !"host.docker.internal".equals(domain);
    }

    private static boolean isValidHostIp(String ip) {
        return IPV4.matcher(ip).matches() && !ip.startsWith("127.");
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
