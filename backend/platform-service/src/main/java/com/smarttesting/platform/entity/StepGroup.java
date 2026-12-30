package com.smarttesting.platform.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import javax.validation.constraints.NotBlank;
import javax.validation.constraints.Size;
import java.time.LocalDateTime;

/**
 * 步骤组资产（项目级可复用步骤片段，照 login_methods 模式）。
 * ref 步活引用本资产，执行时编译期递归内联展开最新版；每次保存自动生成版本快照。
 */
@Data
@TableName("step_group")
@Schema(description = "Project-level reusable step group asset")
public class StepGroup {

    @TableId(type = IdType.ASSIGN_ID)
    @Size(max = 64, message = "id length must be at most 64")
    @Schema(description = "Step group ID", maxLength = 64)
    private String id;

    @Size(max = 64, message = "projectId length must be at most 64")
    @Schema(description = "Project ID (required on create)", maxLength = 64)
    private String projectId;

    @NotBlank(message = "name is required")
    @Size(max = 128, message = "name length must be at most 128")
    @Schema(description = "Asset name", requiredMode = Schema.RequiredMode.REQUIRED, maxLength = 128)
    private String name;

    @Size(max = 512, message = "description length must be at most 512")
    @Schema(description = "Asset description", maxLength = 512)
    private String description;

    @Schema(description = "Ordered steps JSON array (may contain nested group/ref)")
    private String steps;

    @Schema(description = "Input parameter declarations JSON array [{name,type,def,required}]")
    private String params;

    @Schema(description = "Output mappings JSON array [{name,from}]")
    private String outputs;

    @Schema(description = "Current version number")
    private Integer version;

    @Schema(description = "Created by user ID")
    private Long createdBy;

    @Schema(description = "Updated by user ID")
    private Long updatedBy;

    @Schema(description = "Created time")
    private LocalDateTime createdAt;

    @Schema(description = "Updated time")
    private LocalDateTime updatedAt;

    @TableLogic
    @Schema(description = "Logic deleted flag", hidden = true)
    private Integer deleted;
}