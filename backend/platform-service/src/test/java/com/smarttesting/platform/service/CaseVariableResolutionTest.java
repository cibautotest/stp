package com.smarttesting.platform.service;

import com.smarttesting.platform.service.ParameterService.Resolution;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 用例变量前缀解析单测（openspec/changes/case-variables design D3）：
 * case. 查用例变量，env. 查环境变量，不带前缀只查环境变量且不回退。
 */
class CaseVariableResolutionTest {

    private static final Map<String, String> ENV = Map.of(
            "baseUrl", "http://uat",
            "客户.姓名", "李四",
            "柜员", "t001");
    private static final Map<String, String> CASE = Map.of(
            "订单.编号", "1001",
            "客户.姓名", "张三",
            "baseUrl", "http://case");

    private static Resolution resolve(Map<String, String> overrides, String text) {
        return ParameterService.resolve(overrides, ENV, CASE, Collections.singletonList(text));
    }

    @Test
    @DisplayName("case. 前缀取用例变量，env. 前缀取环境变量；同路径两边各取各的")
    void prefixedSources() {
        Resolution r = resolve(null, "${case.订单.编号} ${env.柜员} ${case.客户.姓名} ${env.客户.姓名}");
        assertThat(r.getValues()).containsExactly(
                Map.entry("case.订单.编号", "1001"),
                Map.entry("env.柜员", "t001"),
                Map.entry("case.客户.姓名", "张三"),
                Map.entry("env.客户.姓名", "李四"));
        assertThat(r.getSources()).containsEntry("case.订单.编号", "case").containsEntry("env.柜员", "env");
        assertThat(r.getUnresolved()).isEmpty();
    }

    @Test
    @DisplayName("不带前缀只查环境变量，不回退到用例变量；用例变量有同路径时给出改写建议")
    void unprefixedNeverFallsBack() {
        Resolution r = resolve(null, "${baseUrl} ${订单.编号}");
        assertThat(r.getValues()).containsOnlyKeys("baseUrl");
        assertThat(r.getValues()).containsEntry("baseUrl", "http://uat");
        assertThat(r.getUnresolved()).containsExactly("订单.编号");
        assertThat(r.getSuggestions()).containsExactly(Map.entry("订单.编号", "case.订单.编号"));
    }

    @Test
    @DisplayName("环境里有同名变量时，不带前缀的引用取环境值且不给建议")
    void unprefixedUsesEnv() {
        Resolution r = resolve(null, "${客户.姓名}");
        assertThat(r.getValues()).containsEntry("客户.姓名", "李四");
        assertThat(r.getSuggestions()).isEmpty();
    }

    @Test
    @DisplayName("执行传入按占位符原文覆盖，两边互不影响")
    void overrideByKey() {
        Resolution r = resolve(Map.of("case.订单.编号", "2002", "env.柜员", "t002", "客户.姓名", "王五"),
                "${case.订单.编号} ${env.柜员} ${客户.姓名} ${env.客户.姓名}");
        assertThat(r.getValues()).containsEntry("case.订单.编号", "2002")
                .containsEntry("env.柜员", "t002")
                .containsEntry("客户.姓名", "王五")
                .containsEntry("env.客户.姓名", "李四");
        assertThat(r.getSources()).containsEntry("case.订单.编号", "override").containsEntry("env.客户.姓名", "env");
    }

    @Test
    @DisplayName("用例未选环境：env. 未解析，case. 照常取值")
    void noEnvironment() {
        Resolution r = ParameterService.resolve(null, Map.of(), CASE, List.of("${env.a} ${case.订单.编号}"));
        assertThat(r.getUnresolved()).containsExactly("env.a");
        assertThat(r.getValues()).containsEntry("case.订单.编号", "1001");
    }

    @Test
    @DisplayName("用例变量里不存在的路径计入未解析，解析链按来源只填对应一级")
    void missingCasePath() {
        Resolution r = resolve(null, "${case.不存在} ${case.baseUrl} ${baseUrl}");
        assertThat(r.getUnresolved()).containsExactly("case.不存在");
        assertThat(r.getUnresolvedReasons().get("case.不存在")).isEqualTo("路径不存在或无值");
        assertThat(r.getLevels().get("case.baseUrl")).containsEntry("case", "http://case").containsEntry("env", null);
        // 不带前缀的 baseUrl 取环境值；用例变量里的 baseUrl 不参与
        assertThat(r.getValues()).containsEntry("baseUrl", "http://uat");
        assertThat(r.getLevels().get("baseUrl")).containsEntry("env", "http://uat").containsEntry("case", null);
    }

    @Test
    @DisplayName("单独的 ${case} / ${env} 不算前缀，按环境变量处理")
    void barePrefixIsPlainName() {
        Map<String, String> env = Map.of("case", "环境里的case", "env", "环境里的env");
        Resolution r = ParameterService.resolve(null, env, CASE, List.of("${case} ${env}"));
        assertThat(r.getValues()).containsEntry("case", "环境里的case").containsEntry("env", "环境里的env");
        assertThat(r.getSources()).containsEntry("case", "env");
    }

    @Test
    @DisplayName("无用例变量时与存量行为一致")
    void legacyBehaviourUnchanged() {
        Resolution legacy = ParameterService.resolve(Map.of("a", "1"), ENV, List.of("${客户.姓名} ${nope}"));
        Resolution fresh = ParameterService.resolve(Map.of("a", "1"), ENV, Map.of(), List.of("${客户.姓名} ${nope}"));
        assertThat(fresh.getValues()).isEqualTo(legacy.getValues());
        assertThat(fresh.getUnresolved()).isEqualTo(legacy.getUnresolved());
        assertThat(fresh.getSuggestions()).isEmpty();
    }
}
