package com.smarttesting.platform.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 步骤组资产版本快照。每次保存资产生成一条；回滚 = 以旧快照内容生成新版本。
 */
@Data
@TableName("step_group_version")
@Schema(description = "Step group asset version snapshot")
public class StepGroupVersion {

    @TableId(type = IdType.ASSIGN_ID)
    @Schema(description = "Snapshot ID")
    private String id;

    @Schema(description = "Step group ID")
    private String groupId;

    @Schema(description = "Version number")
    private Integer version;

    @Schema(description = "Snapshot name")
    private String name;

    @Schema(description = "Snapshot description")
    private String description;

    @Schema(description = "Snapshot steps JSON")
    private String steps;

    @Schema(description = "Snapshot input params JSON")
    private String params;

    @Schema(description = "Snapshot output mappings JSON")
    private String outputs;

    @Schema(description = "Created by user ID")
    private Long createdBy;

    @Schema(description = "Created time")
    private LocalDateTime createdAt;
}