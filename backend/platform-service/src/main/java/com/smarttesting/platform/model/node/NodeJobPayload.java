package com.smarttesting.platform.model.node;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

/** 长轮询领取到的作业载荷（契约见 node-agent 的 design.md D3） */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Schema(description = "Job payload returned by the long poll")
public class NodeJobPayload {
    @Schema(description = "Job ID")
    private String jobId;

    @Schema(description = "Engine image to run")
    private String image;

    @Schema(description = "Max runtime in seconds; the agent stops the container afterwards")
    private long maxRuntimeSec;

    @Schema(description = "Environment variables passed to the job container")
    private Map<String, String> env;

    @Schema(description = "Job file written to job.json: jobId, items[], merge")
    private Map<String, Object> jobFile;
}
