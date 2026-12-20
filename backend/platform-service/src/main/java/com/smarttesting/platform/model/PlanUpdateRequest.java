package com.smarttesting.platform.model;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import javax.validation.constraints.Size;

@Data
@Schema(description = "计划信息部分更新请求")
public class PlanUpdateRequest {

    @Size(max = 100, message = "name length must be at most 100")
    @Schema(description = "计划名称（不传表示不修改）", maxLength = 100)
    private String name;

    @Size(max = 512, message = "description length must be at most 512")
    @Schema(description = "计划描述（不传表示不修改）", maxLength = 512)
    private String description;
}
