package com.smarttesting.platform.model;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 注册页项目选项（仅暴露 id/name/description，避免向免登录客户端泄露执行机等配置）
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Project option for registration selection")
public class ProjectOptionResponse {

    @Schema(description = "Project ID")
    private String id;

    @Schema(description = "Project name")
    private String name;

    @Schema(description = "Project description")
    private String description;
}
