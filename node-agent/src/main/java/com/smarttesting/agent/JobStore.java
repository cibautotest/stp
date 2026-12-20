package com.smarttesting.agent;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;

/** 作业文件写入作业目录：<作业目录>/<jobId>/job.json（原子写，仅 agent 可读写） */
public final class JobStore {

    public static final String JOB_FILE = "job.json";

    private final Path jobsDir;
    private final Path jobsHostDir;
    private final ObjectMapper json;

    public JobStore(Path jobsDir, Path jobsHostDir, ObjectMapper json) {
        this.jobsDir = jobsDir;
        this.jobsHostDir = jobsHostDir;
        this.json = json;
    }

    /** 传给 Docker 的宿主机作业目录（容器内只读挂载到 /stp/job） */
    public Path hostDirFor(String jobId) {
        DockerCli.requireValidJobId(jobId);
        return jobsHostDir.resolve(jobId);
    }

    /** 写入作业文件；作业 ID 非法抛出 IllegalArgumentException */
    public Path write(JobPayload job) throws IOException {
        DockerCli.requireValidJobId(job.jobId);
        Path dir = jobsDir.resolve(job.jobId);
        Files.createDirectories(dir);
        Path target = dir.resolve(JOB_FILE);
        Path temp = dir.resolve(JOB_FILE + ".tmp");
        Files.write(temp, json.writerWithDefaultPrettyPrinter().writeValueAsBytes(job.jobFile));
        try {
            // 作业文件需要被引擎容器内的非 root 用户读取：仅 agent（属主）可写，其他用户只读（0644）。
            // 文件内容是用例步骤，密钥等敏感配置通过环境变量单独下发，不写入该文件。
            Files.setPosixFilePermissions(temp, PosixFilePermissions.fromString("rw-r--r--"));
        } catch (UnsupportedOperationException ignore) {
            // Windows 等不支持 POSIX 权限的文件系统：跳过权限设置
        }
        try {
            Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (java.nio.file.AtomicMoveNotSupportedException e) {
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
        }
        return target;
    }

    /** 删除作业目录（不存在时忽略） */
    public void delete(String jobId) {
        if (jobId == null || !jobId.matches("[A-Za-z0-9_-]{1,128}")) return;
        try {
            java.nio.file.Files.walk(jobsDir.resolve(jobId))
                    .sorted(java.util.Comparator.reverseOrder())
                    .forEach(p -> {
                        try {
                            java.nio.file.Files.deleteIfExists(p);
                        } catch (IOException ignore) {
                            // 清理失败不影响后续流程
                        }
                    });
        } catch (IOException ignore) {
            // 目录不存在
        }
    }

    /** 校验 agent 启动条件：作业目录可写 */
    public void ensureWritable() throws IOException {
        Files.createDirectories(jobsDir);
        Path probe = jobsDir.resolve(".agent-write-probe");
        Files.write(probe, new byte[]{1});
        Files.deleteIfExists(probe);
    }
}
