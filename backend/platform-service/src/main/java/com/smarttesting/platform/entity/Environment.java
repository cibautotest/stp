package com.smarttesting.platform.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import javax.validation.constraints.NotBlank;
import javax.validation.constraints.Pattern;
import javax.validation.constraints.Size;
import java.time.LocalDateTime;

/**
 * 项目测试环境：一张项目下的变量表（baseUrl + 嵌套 JSON 变量），供用例与登录方式通过 ${路径} 占位符引用。
 */
@Data
@TableName("environments")
@Schema(description = "Project test environment (variable table)")
public class Environment {

    @TableId(type = IdType.ASSIGN_ID)
    @Size(max = 64, message = "id length must be at most 64")
    @Schema(description = "Environment ID", maxLength = 64)
    private String id;

    @NotBlank(message = "projectId is required")
    @Size(max = 64, message = "projectId length must be at most 64")
    @Schema(description = "Project ID", requiredMode = Schema.RequiredMode.REQUIRED, maxLength = 64)
    private String projectId;

    @NotBlank(message = "name is required")
    @Size(max = 50, message = "name length must be at most 50")
    @Schema(description = "Environment name (e.g. SIT / UAT)", requiredMode = Schema.RequiredMode.REQUIRED, maxLength = 50)
    private String name;

    @Size(max = 255, message = "description length must be at most 255")
    @Schema(description = "Environment description", maxLength = 255)
    private String description;

    @Size(max = 255, message = "baseUrl length must be at most 255")
    @Schema(description = "Base URL of the system under test (equivalent to variables.baseUrl; variables wins)", maxLength = 255)
    private String baseUrl;

    @Size(max = 64, message = "defaultLoginMethodId length must be at most 64")
    @Schema(description = "Default login account (login_methods.id, must belong to the same project); cases bound to an account directly override it", maxLength = 64)
    private String defaultLoginMethodId;

    @Size(max = 200000, message = "variables length must be at most 200000")
    @Schema(description = "Environment variables as a nested JSON object; leaves keep their JSON type and are referenced by path (e.g. 贷款[0].主贷人.姓名)", maxLength = 200000)
    private String variables;

    @Size(max = 20000, message = "hostMapping length must be at most 20000")
    @Schema(description = "Domain resolution mapping as a JSON object (domain → IPv4); injected into platform-node job containers' /etc/hosts and ignored on local executors", maxLength = 20000)
    private String hostMapping;

    @Size(max = 200000, message = "variableSources length must be at most 200000")
    @Schema(description = "Variable source marks as a JSON object (variable path → manual / import / plugin); display only", maxLength = 200000)
    private String variableSources;

    @Schema(description = "Created time")
    private LocalDateTime createdAt;

    @Schema(description = "Updated time")
    private LocalDateTime updatedAt;

    @TableLogic
    @Schema(description = "Logic deleted flag", hidden = true)
    private Integer deleted;
}
