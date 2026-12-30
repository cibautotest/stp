package com.smarttesting.platform.model;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

/**
 * 统一步骤载荷（下发执行引擎）。由 test_cases.steps JSON 的步骤对象映射而来：
 * opType 由类型注册表映射，intent 为该步派生 NLP 行，params 为按类型参数。
 * 执行模式保持 NLP，引擎按 opType 分发（默认 aiAct）。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Structured step payload dispatched to the execute engine (NLP mode, opType-dispatched)")
public class StepPayload {

    @Schema(description = "Stable step id")
    private String id;

    @Schema(description = "Step type short name (act/tap/input/assert/query/...)")
    private String type;

    @Schema(description = "Step name (shown in collapsed card / search / preview)")
    private String name;

    @Schema(description = "Midscene opType (aiAct/aiTap/aiInput/aiAssert/aiQuery/...); select/datePicker/check compile to aiAct")
    private String opType;

    @Schema(description = "Derived NLP intent line for this step")
    private String intent;

    @Schema(description = "Type-specific parameters")
    private Map<String, Object> params;

    @Schema(description = "Whether this step reads/writes Midscene cache (extract types and datePicker default false)")
    private Boolean cacheable;

    @Schema(description = "Runtime output variable for extract steps (Phase 3 writes runtime scope)")
    private String output;
}