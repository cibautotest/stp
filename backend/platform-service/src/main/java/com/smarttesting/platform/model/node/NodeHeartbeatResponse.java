package com.smarttesting.platform.model.node;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.AllArgsConstructor;
import lombok.NoArgsConstructor;
import java.util.List;

/** 心跳响应 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Schema(description = "Heartbeat response")
public class NodeHeartbeatResponse {
    @Schema(description = "Node ID")
    private String nodeId;
    @Schema(description = "Jobs the node must stop")
    private List<String> cancelJobIds;
}
