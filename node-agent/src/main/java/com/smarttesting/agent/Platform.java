package com.smarttesting.agent;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/** 与平台的 HTTP 交互，全部为节点主动发起 */
public interface Platform {

    /** 心跳请求体 */
    final class Heartbeat {
        public String name;
        public String agentVersion;
        public String dockerVersion;
        public Capacity capacity = new Capacity();
        public java.util.Map<String, String> labels = new java.util.TreeMap<>();
        public java.util.List<String> runningJobIds = new java.util.ArrayList<>();
        public java.util.List<String> images = new java.util.ArrayList<>();
    }

    final class Capacity {
        public Integer maxConcurrent;
        public Integer cpuCores;
        public Integer memoryMb;
    }

    /** 心跳响应体 */
    @JsonIgnoreProperties(ignoreUnknown = true)
    final class HeartbeatResponse {
        public String nodeId;
        public java.util.List<String> cancelJobIds;
    }

    /** 登记心跳；平台不可达或凭证无效时抛出 PlatformException */
    HeartbeatResponse heartbeat(Heartbeat request);

    /** 长轮询领作业；无作业返回 null；请求失败抛出 PlatformException */
    JobPayload poll();

    /** 上报作业事件；失败抛出 PlatformException */
    void reportEvent(String jobId, JobEvent event);
}
