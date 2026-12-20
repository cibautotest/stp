package com.smarttesting.platform.model.node;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/** agent 上报的节点容量 */
@Data
@Schema(description = "Node capacity reported by the agent")
public class NodeCapacity {
    private Integer maxConcurrent;
    private Integer cpuCores;
    private Integer memoryMb;

    public NodeCapacity() {}

    public NodeCapacity(Integer maxConcurrent, Integer cpuCores, Integer memoryMb) {
        this.maxConcurrent = maxConcurrent;
        this.cpuCores = cpuCores;
        this.memoryMb = memoryMb;
    }
}
