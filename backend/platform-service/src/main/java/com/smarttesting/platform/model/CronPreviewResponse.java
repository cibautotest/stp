package com.smarttesting.platform.model;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.util.List;

@Data
@Schema(description = "cron 表达式预览")
public class CronPreviewResponse {

    @Schema(description = "cron 表达式（原样回显）")
    private String cronExpression;

    @Schema(description = "人类可读描述")
    private String description;

    @Schema(description = "未来 N 次触发时间（yyyy-MM-dd HH:mm:ss）")
    private List<String> nextTimes;
}
