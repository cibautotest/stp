package com.smarttesting.platform.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import javax.validation.constraints.NotBlank;
import javax.validation.constraints.Pattern;
import javax.validation.constraints.Size;
import java.time.LocalDateTime;

@Data
@Schema(description = "AI model configuration")
@TableName("ai_config")
public class AiConfig {

    @TableId(type = IdType.AUTO)
    @Schema(description = "Configuration ID")
    private Long id;

    @Size(max = 255, message = "baseUrl length must be at most 255")
    @Schema(description = "API base URL", example = "https://api.openai.com/v1", maxLength = 255)
    private String baseUrl;

    @Size(max = 512, message = "apiKey length must be at most 512")
    @Schema(description = "API key", maxLength = 512)
    private String apiKey;

    @NotBlank(message = "modelName is required")
    @Size(max = 100, message = "modelName length must be at most 100")
    @Schema(description = "Model name", example = "gpt-4o", requiredMode = Schema.RequiredMode.REQUIRED, maxLength = 100)
    private String modelName;

    @Size(max = 50, message = "modelFamily length must be at most 50")
    @Schema(description = "Model family", example = "openai", maxLength = 50)
    private String modelFamily;

    @Schema(description = "Whether browser runs in headless mode")
    private Boolean browserHeadless;

    @Pattern(regexp = "ERROR|ALL|error|all", message = "codeScreenshotMode must be ERROR or ALL")
    @Schema(description = "CODE execution screenshot mode: ERROR (failed/AI-fallback steps only, default) or ALL (every step)", allowableValues = {"ERROR", "ALL"})
    private String codeScreenshotMode;

    @Size(max = 255, message = "execBaseUrl length must be at most 255")
    @Schema(description = "Execution model API base URL (carried to the execute engine); blank = execution model not configured", maxLength = 255)
    private String execBaseUrl;

    @Size(max = 512, message = "execApiKey length must be at most 512")
    @Schema(description = "Execution model API key (masked on read, kept when omitted on save)", maxLength = 512)
    private String execApiKey;

    @Size(max = 100, message = "execModelName length must be at most 100")
    @Schema(description = "Execution model name; empty string on save clears the whole execution model group", maxLength = 100)
    private String execModelName;

    @Size(max = 50, message = "execModelFamily length must be at most 50")
    @Schema(description = "Execution model family (Midscene family id, e.g. qwen3-vl)", maxLength = 50)
    private String execModelFamily;

    @TableField(fill = FieldFill.INSERT)
    @Schema(description = "Created time")
    private LocalDateTime createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    @Schema(description = "Updated time")
    private LocalDateTime updatedAt;
}
