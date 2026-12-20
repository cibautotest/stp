package com.smarttesting.platform.model.node;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/** agent 上报的作业事件 */
@Data
@Schema(description = "Job event reported by the agent")
public class NodeJobEventRequest {
    @Schema(description = "STARTED / EXITED / START_FAILED")
    private String type;
    private Integer exitCode;
    private String startedAt;
    private String finishedAt;
    private Boolean cancelled;
    private Boolean timedOut;
    private String error;
    private String logsTail;
}
