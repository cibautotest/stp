package com.smarttesting.agent;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.Collections;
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

    public JobPayload(String jobId, String image, long maxRuntimeSec, Map<String, String> env, JsonNode jobFile) {
        this.jobId = jobId;
        this.image = image;
        this.maxRuntimeSec = maxRuntimeSec;
        this.env = env == null ? Collections.emptyMap() : env;
        this.jobFile = jobFile;
    }
}
