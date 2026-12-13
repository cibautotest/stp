package com.smarttesting.platform.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 用例变量工具单测（openspec/changes/case-variables：D1 校验、D2 前缀与保留名）。
 */
class CaseVariablesTest {

    @Test
    @DisplayName("normalize：叶子统一转字符串，空值返回 null，{} 表示清空")
    void normalizeLeaves() {
        assertThat(CaseVariables.normalize(null)).isNull();
        assertThat(CaseVariables.normalize("  ")).isNull();
        assertThat(CaseVariables.normalize("{}")).isEqualTo("{}");
        assertThat(CaseVariables.normalize("{\"订单\":{\"编号\":1001},\"空\":null}"))
                .isEqualTo("{\"订单\":{\"编号\":\"1001\"},\"空\":\"null\"}");
    }

    @Test
    @DisplayName("normalize：顶层保留名 case / env 被拒绝")
    void normalizeRejectsReserved() {
        assertThatThrownBy(() -> CaseVariables.normalize("{\"case\":{\"x\":\"1\"}}"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("保留名");
        assertThatThrownBy(() -> CaseVariables.normalize("{\"env\":\"1\"}"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("保留名");
        // 非顶层不受限制
        assertThat(CaseVariables.normalize("{\"订单\":{\"env\":\"1\"}}")).isNotNull();
    }

    @Test
    @DisplayName("normalize：沿用环境变量的结构校验")
    void normalizeKeepsVariableRules() {
        assertThatThrownBy(() -> CaseVariables.normalize("[1]"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> CaseVariables.normalize("{\"a\":"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("JSON");
        assertThatThrownBy(() -> CaseVariables.normalize("{\"a(1)\":\"x\"}"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("variablesOf：嵌套对象与数组展开为路径表；非法内容返回空表")
    void variablesOfFlattens() {
        assertThat(CaseVariables.variablesOf("{\"订单\":[{\"编号\":\"1001\"}],\"客户\":{\"姓名\":\"张三\"}}"))
                .containsExactly(
                        Map.entry("订单[0].编号", "1001"),
                        Map.entry("客户.姓名", "张三"));
        assertThat(CaseVariables.variablesOf(null)).isEmpty();
        assertThat(CaseVariables.variablesOf("not json")).isEmpty();
    }

    @Test
    @DisplayName("split：case. / env. 之后还有内容才算前缀")
    void splitPrefix() {
        CaseVariables.Qualified q = CaseVariables.split("case.订单.编号");
        assertThat(q.getSource()).isEqualTo("case");
        assertThat(q.getPath()).isEqualTo("订单.编号");
        assertThat(CaseVariables.split("env.baseUrl").getSource()).isEqualTo("env");
        assertThat(CaseVariables.split("case")).isNull();
        assertThat(CaseVariables.split("env.")).isNull();
        assertThat(CaseVariables.split("caseWorker.id")).isNull();
        assertThat(CaseVariables.split("baseUrl")).isNull();
    }

    @Test
    @DisplayName("alignSources：与变量树对齐，缺失的按手工")
    void alignSources() {
        String aligned = CaseVariables.alignSources("{\"客户.姓名\":\"import\",\"已删\":\"import\"}",
                Map.of("客户.姓名", "张三", "baseUrl", "http://x"));
        assertThat(aligned).contains("\"客户.姓名\":\"import\"").contains("\"baseUrl\":\"manual\"").doesNotContain("已删");
    }
}
