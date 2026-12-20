package com.smarttesting.platform.model.node;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 创建节点的响应：节点凭证只在这里返回一次 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Schema(description = "Created execution node: the token is returned only once")
public class NodeCreateResponse {
    @Schema(description = "Node ID")
    private String id;
    @Schema(description = "Node name")
    private String name;
    @Schema(description = "Node token (returned only once)")
    private String token;
    @Schema(description = "Max concurrent job containers")
    private Integer maxConcurrent;
}
