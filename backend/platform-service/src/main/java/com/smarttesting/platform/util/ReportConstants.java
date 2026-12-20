package com.smarttesting.platform.util;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Set;

/**
 * 报告生命周期常量与纯函数工具：状态枚举、执行方式、命名规则、状态归一。
 */
public final class ReportConstants {

    private ReportConstants() {
    }

    /** 用例报告状态（reports.status） */
    public static final String STATUS_PENDING = "pending";
    public static final String STATUS_STARTING = "starting";
    public static final String STATUS_RUNNING = "running";
    public static final String STATUS_SUCCESS = "success";
    public static final String STATUS_ERROR = "error";
    public static final String STATUS_CANCEL = "cancel";

    /** 计划报告状态（plan_reports.status） */
    public static final String PLAN_STATUS_RUNNING = "running";
    public static final String PLAN_STATUS_COMPLETED = "completed";
    public static final String PLAN_STATUS_CANCEL = "cancel";

    /** 执行方式 */
    public static final String TRIGGER_MANUAL = "manual";
    public static final String TRIGGER_SCHEDULED = "scheduled";

    /** 报告类型 */
    public static final String TYPE_SINGLE = "SINGLE";
    public static final String TYPE_BATCH = "BATCH";
    public static final String TYPE_LEGACY_BATCH = "LEGACY_BATCH";

    public static final Set<String> TERMINAL_CASE_STATUSES = Set.of(STATUS_SUCCESS, STATUS_ERROR, STATUS_CANCEL);
    public static final Set<String> NON_TERMINAL_CASE_STATUSES = Set.of(STATUS_PENDING, STATUS_STARTING, STATUS_RUNNING);

    private static final DateTimeFormatter NAME_TIME_FORMAT = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss");

    public static boolean isTerminal(String status) {
        return status != null && TERMINAL_CASE_STATUSES.contains(status);
    }

    public static boolean isNonTerminal(String status) {
        return status != null && NON_TERMINAL_CASE_STATUSES.contains(status);
    }

    /** 报告名称中的时间部分：MM-DD HH:MM:SS */
    public static String formatNameTime(LocalDateTime time) {
        return (time == null ? LocalDateTime.now() : time).format(NAME_TIME_FORMAT);
    }

    /** 用例报告名称：{用例名称}-{MM-DD HH:MM:SS} */
    public static String caseReportName(String caseName, LocalDateTime time) {
        String base = sanitize(caseName, "用例报告");
        return base + "-" + formatNameTime(time);
    }

    /** 计划报告名称：{计划名称}-{MM-DD HH:MM:SS} */
    public static String planReportName(String planName, LocalDateTime time) {
        String base = sanitize(planName, "测试计划");
        return base + "-" + formatNameTime(time);
    }

    /** 手动批量合并报告名称：批量执行-{MM-DD HH:MM:SS} */
    public static String batchReportName(LocalDateTime time) {
        return "批量执行-" + formatNameTime(time);
    }

    public static String sanitize(String name, String fallback) {
        String base = name == null || name.isBlank() ? fallback : name.trim();
        base = base.replaceAll("[\\\\/:*?\"<>|\\r\\n\\t]+", "_");
        if (base.length() > 200) {
            base = base.substring(0, 200);
        }
        return base;
    }

    /** 执行端回调状态 → 用例报告终态（success/error/cancel） */
    public static String normalizeTerminalStatus(String engineStatus) {
        if (engineStatus == null) return STATUS_ERROR;
        String s = engineStatus.trim().toLowerCase();
        if ("success".equals(s) || "completed".equals(s) || "passed".equals(s)) return STATUS_SUCCESS;
        if ("cancel".equals(s) || "cancelled".equals(s) || "canceled".equals(s)) return STATUS_CANCEL;
        return STATUS_ERROR;
    }

    /** 执行端状态轮询 → 用例报告状态 */
    public static String mapRemoteStatus(String remoteStatus) {
        if (remoteStatus == null) return STATUS_RUNNING;
        String s = remoteStatus.trim().toLowerCase();
        if ("pending".equals(s) || "queued".equals(s)) return STATUS_PENDING;
        if ("running".equals(s) || "started".equals(s)) return STATUS_RUNNING;
        if ("completed".equals(s) || "success".equals(s) || "passed".equals(s)) return STATUS_SUCCESS;
        if ("cancelled".equals(s) || "canceled".equals(s) || "cancel".equals(s)) return STATUS_CANCEL;
        return STATUS_ERROR;
    }

    /** 旧版本报告状态 → 新枚举（兼容未迁移/测试数据） */
    public static String mapLegacyStatus(String status) {
        if (status == null) return STATUS_PENDING;
        String s = status.trim().toLowerCase();
        switch (s) {
            case "success":
            case "passed":
                return STATUS_SUCCESS;
            case "failed":
            case "fail":
            case "error":
                return STATUS_ERROR;
            case "cancelled":
            case "canceled":
            case "cancel":
                return STATUS_CANCEL;
            case "pending":
            case "queued":
                return STATUS_PENDING;
            case "running":
            case "starting":
            case "started":
                return STATUS_RUNNING;
            default:
                return s;
        }
    }
}
