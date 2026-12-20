package com.smarttesting.platform.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("execution_nodes")
@Schema(description = "Managed execution node (runs engine containers)")
public class ExecutionNode {

    @TableId(type = IdType.ASSIGN_ID)
    @Schema(description = "Node ID")
    private String id;

    @Schema(description = "Node name")
    private String name;

    @Schema(description = "Node token (secret, never returned in lists)", hidden = true)
    private String token;

    @Schema(description = "Max concurrent job containers")
    private Integer maxConcurrent;

    @Schema(description = "Node labels JSON object (reserved)")
    private String labels;

    @Schema(description = "Status: ONLINE / OFFLINE / DISABLED")
    private String status;

    @Schema(description = "Capacity JSON (cpuCores, memoryMb)")
    private String capacityJson;

    @Schema(description = "Local engine images JSON array")
    private String localImages;

    @Schema(description = "Running job IDs JSON array")
    private String runningJobIds;

    @Schema(description = "Agent version")
    private String agentVersion;

    @Schema(description = "Docker version reported by the agent")
    private String dockerVersion;

    @Schema(description = "Last heartbeat time")
    private LocalDateTime lastHeartbeatAt;

    @Schema(description = "Created time")
    private LocalDateTime createdAt;

    @Schema(description = "Updated time")
    private LocalDateTime updatedAt;

    @TableLogic
    @Schema(description = "Logic deleted flag", hidden = true)
    private Integer deleted;
}
