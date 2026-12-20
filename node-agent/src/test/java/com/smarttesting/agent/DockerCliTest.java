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
    @DisplayName("docker run 参数：禁用拉取镜像、标签、资源限制、能力丢弃、共享内存、带 z 标签的只读挂载、逐项 -e")
    void buildRunArgs() {
        Config config = config(Paths.get("/stp-jobs"), Paths.get("C:\\stp-jobs"));
        List<String> args = DockerCli.buildRunArgs(config, "job-1", "C:\\stp-jobs\\job-1", "reg/stp/execute:1.0",
                Map.of("B", "2", "A", "1 x"));

        assertThat(args).startsWith("run", "-d", "--pull", "never", "--name", "stp-job-job-1");
        assertThat(args).contains("--label", "stp.job.id=job-1",
                "--memory", "2g", "--cpus", "2", "--pids-limit", "512",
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
    @DisplayName("参数列表中不含 shell 及 -c：命令直接作为参数传给 docker")
    void noShell() {
        List<String> command = DockerCli.runCommand(DockerCli.buildRunArgs(config(Paths.get("/j"), Paths.get("/j")),
                "job-1", "/j/job-1", "img", Collections.emptyMap()));
        assertThat(command.get(0)).isEqualTo("docker");
        assertThat(command).doesNotContain("sh", "-c", "bash", "&&", "|");
    }

    @Test
    @DisplayName("作业 ID 含路径分隔符或非法字符时拒绝构造命令")
    void invalidJobId() {
        assertThatThrownBy(() -> DockerCli.buildRunArgs(config(Paths.get("/j"), Paths.get("/j")),
                "a/../b", "/j/a", "img", Collections.emptyMap())).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> DockerCli.buildRunArgs(config(Paths.get("/j"), Paths.get("/j")),
                "x;rm -rf /", "/j/x", "img", Collections.emptyMap())).isInstanceOf(IllegalArgumentException.class);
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
