package com.smarttesting.platform.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDateTime;

/** 执行引擎镜像版本：is_current = 1 的那一行是当前版本 */
@Data
@Schema(description = "执行引擎镜像版本")
@TableName("engine_image_versions")
public class EngineImageVersion {

    @TableId(type = IdType.AUTO)
    @Schema(description = "主键")
    private Long id;

    @Schema(description = "镜像完整名称，如 registry.example.com/stp/execute-service:1.0.0")
    private String image;

    @Schema(description = "内部版本标识（用于历史记录唯一性）")
    private String version;

    @Schema(description = "是否当前版本")
    private Integer isCurrent;

    @Schema(description = "发布人")
    private String publishedBy;

    @Schema(description = "发布时间")
    private LocalDateTime publishedAt;

    @Schema(description = "备注")
    private String remark;
}
