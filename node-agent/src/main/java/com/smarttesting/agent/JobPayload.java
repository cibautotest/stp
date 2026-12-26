package com.smarttesting.agent;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/** 平台长轮询下发的一个作业 */
public final class JobPayload {
    public final String jobId;
    public final String image;
    public final long maxRuntimeSec;
    /** 作业容器的环境变量，由平台给出，agent 原样透传 */
    public final Map<String, String> env;
    /** 作业文件内容（jobId + items[] + 可选 merge），原样写入 job.json */
    public final JsonNode jobFile;
    /** 作业容器额外的 /etc/hosts 映射（"域名:IP"），由平台按环境域名解析配置下发；老版本平台不下发该字段时为空列表 */
    public final List<String> extraHosts;

    public JobPayload(String jobId, String image, long maxRuntimeSec, Map<String, String> env, JsonNode jobFile) {
        this(jobId, image, maxRuntimeSec, env, jobFile, Collections.emptyList());
    }

    public JobPayload(String jobId, String image, long maxRuntimeSec, Map<String, String> env, JsonNode jobFile,
                      List<String> extraHosts) {
        this.jobId = jobId;
        this.image = image;
        this.maxRuntimeSec = maxRuntimeSec;
        this.env = env == null ? Collections.emptyMap() : env;
        this.jobFile = jobFile;
        this.extraHosts = extraHosts == null ? Collections.emptyList() : new ArrayList<>(extraHosts);
    }
}
