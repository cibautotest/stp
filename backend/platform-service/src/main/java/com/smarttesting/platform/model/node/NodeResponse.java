package com.smarttesting.platform.model.node;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** 执行节点（列表与详情用，绝不包含凭证） */
@Data
@Schema(description = "Execution node (never contains the token)")
public class NodeResponse {
    private String id;
    private String name;
    private Integer maxConcurrent;
    private Map<String, String> labels;
    private String status;
    private Integer cpuCores;
    private Integer memoryMb;
    private List<String> localImages;
    private List<String> runningJobIds;
    private String agentVersion;
    private String dockerVersion;
    private LocalDateTime lastHeartbeatAt;
    private LocalDateTime createdAt;
}
