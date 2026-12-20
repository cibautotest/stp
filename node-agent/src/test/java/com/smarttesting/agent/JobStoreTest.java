package com.smarttesting.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JobStoreTest {

    private final ObjectMapper json = new ObjectMapper();

    @Test
    @DisplayName("合法作业 ID：写入 job.json，内容与下发一致")
    void writesJobFile(@TempDir Path dir) throws Exception {
        JobStore store = new JobStore(dir, dir, json);
        JobPayload job = new JobPayload("job-1", "img", 60, null,
                json.readTree("{\"jobId\":\"job-1\",\"items\":[]}"));

        Path written = store.write(job);

        assertThat(written).isEqualTo(dir.resolve("job-1").resolve("job.json"));
        assertThat(Files.readString(written, StandardCharsets.UTF_8)).contains("\"jobId\" : \"job-1\"");
        assertThat(Files.list(dir.resolve("job-1"))).hasSize(1);
    }

    @Test
    @DisplayName("非法作业 ID 被拒绝，不会写到作业目录之外")
    void rejectsInvalidJobId(@TempDir Path dir) {
        JobStore store = new JobStore(dir, dir, json);

        assertThatThrownBy(() -> store.hostDirFor("a/b")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> store.write(new JobPayload("../escape", "img", 0, null, JsonNodeFactory.instance.objectNode())))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(dir.resolve("escape")).doesNotExist();
    }

    @Test
    @DisplayName("设置 STP_JOBS_HOST_DIR 时挂载源使用宿主机路径，未设置时使用作业目录本身")
    void hostDirOverride(@TempDir Path dir) {
        assertThat(new JobStore(dir, Path.of("C:\\stp-jobs"), json).hostDirFor("job-1").toString())
                .isEqualTo("C:\\stp-jobs\\job-1");
        assertThat(new JobStore(dir, dir, json).hostDirFor("job-1")).isEqualTo(dir.resolve("job-1"));
    }

    @Test
    @DisplayName("删除作业目录；删除后目录不存在")
    void delete(@TempDir Path dir) throws Exception {
        JobStore store = new JobStore(dir, dir, json);
        store.write(new JobPayload("job-1", "img", 0, null, JsonNodeFactory.instance.objectNode()));

        store.delete("job-1");

        assertThat(dir.resolve("job-1")).doesNotExist();
    }
}
