package com.smarttesting.platform.model;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * AI 优化采纳率统计。
 * 步骤采纳率：已应用的优化结果里，原样保留（未修改、未删除）的 AI 步骤占 AI 产出步骤的比例。
 * 应用率：应用次数占优化次数的比例（展示了结果但没有应用的算未应用）。
 */
@Data
@Schema(description = "AI optimization adoption statistics")
public class NlpOptimizeStats {

    @Schema(description = "Statistics window in days")
    private int windowDays;

    @Schema(description = "Optimizations that returned a result")
    private int optimizeCount;

    @Schema(description = "Optimizations whose result was applied")
    private int appliedCount;

    @Schema(description = "Optimizations explicitly discarded by the user")
    private int discardedCount;

    @Schema(description = "appliedCount / optimizeCount in percent; null when there is no data")
    private Double applyRate;

    @Schema(description = "Steps produced by AI in applied results")
    private int aiStepCount;

    @Schema(description = "AI steps kept unchanged in applied results")
    private int adoptedStepCount;

    @Schema(description = "adoptedStepCount / aiStepCount in percent; null when no result was applied")
    private Double stepAdoptionRate;

    @Schema(description = "Last 7 days, oldest first")
    private List<Day> daily = new ArrayList<>();

    @Data
    @Schema(description = "One day of adoption statistics")
    public static class Day {
        @Schema(description = "yyyy-MM-dd")
        private String date;

        @Schema(description = "Optimizations that day")
        private int optimizeCount;

        @Schema(description = "Applied optimizations that day")
        private int appliedCount;

        @Schema(description = "Step adoption rate that day in percent; null when nothing was applied")
        private Double stepAdoptionRate;
    }
}
