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

    @Schema(description = "Parameterization suggestions that need human confirmation (only for candidates whose text no longer appears in the optimized text)")
    private List<String> suggestions = new ArrayList<>();

    @Schema(description = "Variables applied by best guess (ambiguous / semantic) rather than exact value match; the step is flagged needs_confirmation")
    private List<String> guessedParameters = new ArrayList<>();

    @Schema(description = "Guessed replacements, each with alternative variables ordered by likelihood (the first one is currently applied)")
    private List<Candidate> candidates = new ArrayList<>();

    @Schema(description = "Values the AI suggests turning into NEW environment variables (no existing variable covers them); the user decides whether to add them to the environment")
    private List<NewParameter> newParameters = new ArrayList<>();

    @Schema(description = "Warnings produced during optimization")
    private List<String> warnings = new ArrayList<>();

    @Schema(description = "One-line summary")
    private String summary;

    @Schema(description = "Id of the optimization record; report apply / discard on /nlp/{optimizeId}/adoption. Null when the record could not be saved")
    private String optimizeId;

    @Data
    @Schema(description = "One optimized step")
    public static class Step {
        @Schema(description = "Step id, 1-based")
        private int stepId;

        @Schema(description = "1-based line number of the source step this step was derived from")
        private int sourceIndex;

        @Schema(description = "Execution order, 1-based")
        private int sequence;

        @Schema(description = "True when the step text was produced by the optimization; false for lines passed through unchanged or kept as the original after a fallback (those are not counted in the adoption rate)")
        private boolean aiProduced;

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

        @Schema(description = "Structured actions when operationMethod is formFill (parsed from the instruction); empty otherwise")
        private List<FormFillAction> actions = new ArrayList<>();
    }

    @Data
    @Schema(description = "One action of a formFill step")
    public static class FormFillAction {
        @Schema(description = "input / select / check / uncheck / radio")
        private String type;

        @Schema(description = "Field name as written in the instruction (matched against labels on the page at run time)")
        private String field;

        @Schema(description = "Value to input / option to select; empty for check / uncheck")
        private String value;
    }

    @Data
    @Schema(description = "One guessed parameter replacement")
    public static class Candidate {
        @Schema(description = "variable|text")
        private String id;

        @Schema(description = "ambiguous (several variables share the value) / semantic (inferred from wording)")
        private String kind;

        @Schema(description = "Literal text that was replaced")
        private String text;

        @Schema(description = "Variable currently applied")
        private String variable;

        @Schema(description = "Alternative variables, most likely first")
        private List<Option> options = new ArrayList<>();
    }

    @Data
    @Schema(description = "One alternative variable")
    public static class Option {
        @Schema(description = "Variable path")
        private String variable;

        @Schema(description = "Current value of the variable in the selected environment")
        private String value;

        @Schema(description = "exact (value matched) / ai (model judgement) / rule (deterministic fallback)")
        private String source;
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

    @Data
    @Schema(description = "A value the AI suggests turning into a new environment variable")
    public static class NewParameter {
        @Schema(description = "Literal text in the steps that could become a variable")
        private String text;

        @Schema(description = "Suggested variable name")
        private String name;

        @Schema(description = "Why it is worth parametrizing")
        private String reason;

        @Schema(description = "1-based step lines where the text occurs")
        private List<Integer> lines = new ArrayList<>();
    }
}
