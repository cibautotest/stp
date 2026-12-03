package com.smarttesting.platform.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 含占位符用例的分片缓存：按 (case_id, cache_key) 保存多份 Midscene 缓存。
 * 不含占位符的用例仍使用 test_cases.cache_content。
 */
@Data
@TableName("case_caches")
@Schema(description = "Sharded Midscene cache of a parameterized case")
public class CaseCache {

    @TableId(type = IdType.AUTO)
    @Schema(description = "Row ID")
    private Long id;

    @Schema(description = "Case ID")
    private String caseId;

    @Schema(description = "Cache shard key (env_{environmentId} / base)")
    private String cacheKey;

    @Schema(description = "Midscene cache content")
    private String content;

    @TableField(fill = FieldFill.INSERT)
    @Schema(description = "Created time")
    private LocalDateTime createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    @Schema(description = "Updated time")
    private LocalDateTime updatedAt;
}
