package com.smarttesting.platform.model;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import javax.validation.constraints.NotBlank;
import javax.validation.constraints.Pattern;
import javax.validation.constraints.Size;
import java.util.List;

/**
 * 一条被勾选的映射：把 NLP 中第 occurrences 处出现的 text 替换为 ${variable}。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Selected parameterization mapping")
public class ParameterizeSelection {

    /**
     * 环境变量路径（如 贷款[0].参贷人[1].手机号码）。路径语法由 VariablePath 校验，
     * 不能用标识符正则限制：中文 key / 数组下标 / '.' 分隔符都合法。
     */
    @NotBlank(message = "variable is required")
    @Size(max = 200, message = "variable length must be at most 200")
    @Schema(description = "Environment variable path (e.g. 贷款[0].参贷人[1].手机号码)", requiredMode = Schema.RequiredMode.REQUIRED, maxLength = 200)
    private String variable;

    @NotBlank(message = "text is required")
    @Size(max = 200, message = "text length must be at most 200")
    @Schema(description = "Literal text in the NLP to replace", requiredMode = Schema.RequiredMode.REQUIRED, maxLength = 200)
    private String text;

    @NotBlank(message = "kind is required")
    @Pattern(regexp = "^(exact|disambiguate|semantic)$", message = "kind must be exact / disambiguate / semantic")
    @Schema(description = "Mapping kind (semantic skips the word-boundary rule)", requiredMode = Schema.RequiredMode.REQUIRED)
    private String kind;

    @Size(max = 1000, message = "occurrences must contain at most 1000 items")
    @Schema(description = "0-based occurrence indexes of text in the NLP (from the propose response)")
    private List<Integer> occurrences;
}
