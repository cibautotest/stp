package com.smarttesting.platform.model;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * NLP 优化结果：结构化步骤（供前端渲染步骤气泡）+ 优化后的步骤文本（一步一行，落库内容）。
 */
@Data
@Schema(description = "NLP optimization result")
public class NlpOptimizeResult {

    public static final String STATUS_OPTIMIZED = "optimized";
    public static final String STATUS_NEEDS_CONFIRMATION = "needs_confirmation";
    public static final String STATUS_MANUAL_REVIEW = "manual_review";

    @Schema(description = "Optimization mode: full / rewrite")
    private String mode;

    @Schema(description = "Overall status; always 'optimized' when the request succeeds")
    private String status;

    @Schema(description = "Optimized step text, one step per line (what gets saved to the test case)")
    private String nlp;

    @Schema(description = "Structured steps in execution order")
    private List<Step> steps = new ArrayList<>();

    @Schema(description = "Placeholder names present in the optimized text")
    private List<String> parameters = new ArrayList<>();

    @Schema(description = "Environment variables auto-applied in this run (exact matches only)")
    private List<String> appliedParameters = new ArrayList<>();

    @Schema(description = "Parameterization suggestions that need human confirmation")
    private List<String> suggestions = new ArrayList<>();

    @Schema(description = "Warnings produced during optimization")
    private List<String> warnings = new ArrayList<>();

    @Schema(description = "One-line summary")
    private String summary;

    @Data
    @Schema(description = "One optimized step")
    public static class Step {
        @Schema(description = "Step id, 1-based")
        private int stepId;

        @Schema(description = "1-based line number of the source step this step was derived from")
        private int sourceIndex;

        @Schema(description = "Execution order, 1-based")
        private int sequence;

        @Schema(description = "Operation method (Midscene-compatible API name or file action)")
        private String operationMethod;

        @Schema(description = "Operation type: input / click / assert / wait / other")
        private String operationType;

        @Schema(description = "UI target described by the step; empty when the source did not specify one")
        private String target;

        @Schema(description = "Natural-language instruction for the execution engine")
        private String instruction;

        @Schema(description = "Whether the step contains content that changes on every run (captcha, current date, random value)")
        private boolean dynamic;

        @Schema(description = "explicit / inferred")
        private String informationSource;

        @Schema(description = "Model confidence, 0-100")
        private Integer confidence;

        @Schema(description = "optimized / needs_confirmation / manual_review")
        private String status;

        @Schema(description = "Problems found on this step")
        private List<String> issues = new ArrayList<>();

        @Schema(description = "Placeholder names referenced by this step")
        private List<String> parameters = new ArrayList<>();

        @Schema(description = "Instruction split into text / parameter segments for highlighting")
        private List<Segment> segments = new ArrayList<>();
    }

    @Data
    @Schema(description = "Instruction segment")
    public static class Segment {
        @Schema(description = "text / parameter / escape")
        private String type;

        @Schema(description = "Segment text")
        private String text;

        @Schema(description = "Placeholder path; null for text segments")
        private String name;
    }
}
