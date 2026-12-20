package com.smarttesting.platform.model.node;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import java.util.List;
import java.util.Map;

/** agent 心跳请求 */
@Data
@Schema(description = "Agent heartbeat request")
public class NodeHeartbeatRequest {
    private String name;
    private String agentVersion;
    private String dockerVersion;
    private NodeCapacity capacity;
    private Map<String, String> labels;
    private List<String> runningJobIds;
    private List<String> images;
}
