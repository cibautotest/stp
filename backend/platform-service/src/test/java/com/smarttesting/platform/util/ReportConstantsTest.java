package com.smarttesting.platform.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

/** 报告命名、状态归一纯函数单测 */
class ReportConstantsTest {

    @Test
    @DisplayName("用例报告名称：用例名称-时间，非法字符替换为下划线")
    void caseReportName() {
        LocalDateTime time = LocalDateTime.of(2026, 12, 18, 14, 30, 5);
        assertThat(ReportConstants.caseReportName("登录流程验证", time)).isEqualTo("登录流程验证-12-18 14:30:05");
        assertThat(ReportConstants.caseReportName("a/b:c*?", time)).isEqualTo("a_b_c_-12-18 14:30:05");
        assertThat(ReportConstants.caseReportName("  ", time)).isEqualTo("用例报告-12-18 14:30:05");
    }

    @Test
    @DisplayName("计划报告与批量合并报告命名")
    void planAndBatchReportName() {
        LocalDateTime time = LocalDateTime.of(2026, 1, 2, 3, 4, 5);
        assertThat(ReportConstants.planReportName("核心回归", time)).isEqualTo("核心回归-01-02 03:04:05");
        assertThat(ReportConstants.batchReportName(time)).isEqualTo("批量执行-01-02 03:04:05");
    }

    @Test
    @DisplayName("执行端终态归一：completed/passed→success，cancelled→cancel，其余→error")
    void normalizeTerminalStatus() {
        assertThat(ReportConstants.normalizeTerminalStatus("COMPLETED")).isEqualTo("success");
        assertThat(ReportConstants.normalizeTerminalStatus("passed")).isEqualTo("success");
        assertThat(ReportConstants.normalizeTerminalStatus("CANCELLED")).isEqualTo("cancel");
        assertThat(ReportConstants.normalizeTerminalStatus("FAILED")).isEqualTo("error");
        assertThat(ReportConstants.normalizeTerminalStatus(null)).isEqualTo("error");
    }

    @Test
    @DisplayName("轮询状态映射与终态判定")
    void mapRemoteStatusAndTerminal() {
        assertThat(ReportConstants.mapRemoteStatus("pending")).isEqualTo("pending");
        assertThat(ReportConstants.mapRemoteStatus("queued")).isEqualTo("pending");
        assertThat(ReportConstants.mapRemoteStatus("running")).isEqualTo("running");
        assertThat(ReportConstants.mapRemoteStatus("completed")).isEqualTo("success");
        assertThat(ReportConstants.mapRemoteStatus("cancelled")).isEqualTo("cancel");
        assertThat(ReportConstants.mapRemoteStatus("failed")).isEqualTo("error");
        assertThat(ReportConstants.isTerminal("success")).isTrue();
        assertThat(ReportConstants.isTerminal("error")).isTrue();
        assertThat(ReportConstants.isTerminal("cancel")).isTrue();
        assertThat(ReportConstants.isTerminal("pending")).isFalse();
        assertThat(ReportConstants.isTerminal("starting")).isFalse();
        assertThat(ReportConstants.isTerminal("running")).isFalse();
    }
}
