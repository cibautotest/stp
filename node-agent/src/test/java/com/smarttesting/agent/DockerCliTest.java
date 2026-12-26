package com.smarttesting.agent;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DockerCliTest {

    private static Config config(Path jobsDir, Path hostDir) {
        return new Config("http://p", "t", jobsDir, hostDir, "node", 2, "2g", "2", "1g",
                10_000, 5_000, 30_000);
    }

    @Test
    @DisplayName("docker run 参数：禁用拉取镜像、标签、资源限制、主机网关映射、能力丢弃、共享内存、带 z 标签的只读挂载、逐项 -e")
    void buildRunArgs() {
        Config config = config(Paths.get("/stp-jobs"), Paths.get("C:\\stp-jobs"));
        List<String> args = DockerCli.buildRunArgs(config, "job-1", "C:\\stp-jobs\\job-1", "reg/stp/execute:1.0",
                Map.of("B", "2", "A", "1 x"), true, Collections.emptyList());

        assertThat(args).startsWith("run", "-d", "--pull", "never", "--name", "stp-job-job-1");
        assertThat(args).contains("--label", "stp.job.id=job-1",
                "--memory", "2g", "--cpus", "2", "--pids-limit", "512",
                "--network", "bridge",
                "--add-host", "host.docker.internal:host-gateway",
                "--cap-drop", "ALL", "--security-opt", "no-new-privileges",
                "--shm-size", "1g",
                "-v", "C:\\stp-jobs\\job-1:/stp/job:ro,z");
        // 环境变量逐项 -e，按名称排序，值原样保留
        int a = args.indexOf("-e");
        assertThat(args.get(a + 1)).isEqualTo("A=1 x");
        assertThat(args.get(a + 3)).isEqualTo("B=2");
        assertThat(args).endsWith("-e", "STP_JOB_DIR=/stp/job", "reg/stp/execute:1.0", "npm", "run", "job");
    }

    @Test
    @DisplayName("老版本 Docker（不支持 host-gateway）：不传 --add-host，其余参数不变")
    void buildRunArgsWithoutHostGateway() {
        List<String> args = DockerCli.buildRunArgs(config(Paths.get("/stp-jobs"), Paths.get("/stp-jobs")),
                "job-1", "/stp-jobs/job-1", "reg/stp/execute:1.0", Collections.emptyMap(), false, Collections.emptyList());

        assertThat(args).doesNotContain("--add-host", "host.docker.internal:host-gateway");
        assertThat(args).contains("--network", "bridge", "--shm-size", "1g");
    }

    @Test
    @DisplayName("环境域名解析映射：逐条 --add-host 注入，非法条目防御性丢弃（保留 host.docker.internal 固定映射）")
    void buildRunArgsWithExtraHosts() {
        List<String> args = DockerCli.buildRunArgs(config(Paths.get("/stp-jobs"), Paths.get("/stp-jobs")),
                "job-1", "/stp-jobs/job-1", "reg/stp/execute:1.0", Collections.emptyMap(), true,
                Arrays.asList("Test.Example.com:10.1.2.3", "api.example.com:10.1.2.4:evil", "localhost:10.1.2.3",
                        "host.docker.internal:10.1.2.3", "loop.example.com:127.0.0.1", "bad ip:10.1.2.4",
                        "x.example.com:10.1.2.999"));

        assertThat(args).contains("--add-host", "test.example.com:10.1.2.3",
                "--add-host", "host.docker.internal:host-gateway");
        assertThat(Collections.frequency(args, "test.example.com:10.1.2.3")).isEqualTo(1);
        assertThat(args).doesNotContain("api.example.com:10.1.2.4:evil", "localhost:10.1.2.3",
                "host.docker.internal:10.1.2.3", "loop.example.com:127.0.0.1", "bad ip:10.1.2.4",
                "x.example.com:10.1.2.999");
        assertThat(DockerCli.sanitizeExtraHosts(null)).isEmpty();
    }

    @Test
    @DisplayName("Docker 版本判定 host-gateway：20.10 起支持，更早或不认识按不支持处理")
    void supportsHostGatewayVersions() {
        assertThat(DockerCli.supportsHostGateway("1.13.1")).isFalse();
        assertThat(DockerCli.supportsHostGateway("19.03.15")).isFalse();
        assertThat(DockerCli.supportsHostGateway("20.9.2")).isFalse();
        assertThat(DockerCli.supportsHostGateway("20.10.0")).isTrue();
        assertThat(DockerCli.supportsHostGateway("27.0.0")).isTrue();
        assertThat(DockerCli.supportsHostGateway("unknown")).isFalse();
        assertThat(DockerCli.supportsHostGateway((String) null)).isFalse();
    }

    @Test
    @DisplayName("参数列表中不含 shell 及 -c：命令直接作为参数传给 docker")
    void noShell() {
        List<String> command = DockerCli.runCommand(DockerCli.buildRunArgs(config(Paths.get("/j"), Paths.get("/j")),
                "job-1", "/j/job-1", "img", Collections.emptyMap(), true, Collections.emptyList()));
        assertThat(command.get(0)).isEqualTo("docker");
        assertThat(command).doesNotContain("sh", "-c", "bash", "&&", "|");
    }

    @Test
    @DisplayName("作业 ID 含路径分隔符或非法字符时拒绝构造命令")
    void invalidJobId() {
        assertThatThrownBy(() -> DockerCli.buildRunArgs(config(Paths.get("/j"), Paths.get("/j")),
                "a/../b", "/j/a", "img", Collections.emptyMap(), true, Collections.emptyList())).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> DockerCli.buildRunArgs(config(Paths.get("/j"), Paths.get("/j")),
                "x;rm -rf /", "/j/x", "img", Collections.emptyMap(), true, Collections.emptyList())).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("命令前缀固定为 docker")
    void runCommandPrefix() {
        assertThat(DockerCli.runCommand(Arrays.asList("run", "-d"))).containsExactly("docker", "run", "-d");
    }

    @Test
    @DisplayName("列出作业容器的格式模板不含引号（Windows 下双引号会在传参时被吞掉，Go 模板又不认单引号）")
    void labeledListTemplateHasNoQuotes() {
        List<String> args = DockerCli.labeledListArgs();

        assertThat(String.join(" ", args)).doesNotContain("\"", "'");
        assertThat(args.get(args.size() - 1)).isEqualTo("{{.Names}}|{{.State}}");
        assertThat(DockerCli.jobIdOf("stp-job-job-1")).isEqualTo("job-1");
        assertThat(DockerCli.jobIdOf("stp-job-a/b")).isNull();
        assertThat(DockerCli.jobIdOf("mysql")).isNull();
    }
}
