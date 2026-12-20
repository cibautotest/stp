package com.smarttesting.platform.model;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 用例执行配置解析与默认值单测：
 * 存量用例无配置 → 不登录、自然语言执行、有头、开启深度定位；
 * 执行方式按用户是否配置个人执行机地址决定（有 → LOCAL，无 → PLATFORM）。
 */
class CaseExecutionConfigTest {

    @Test
    @DisplayName("无配置默认值：用户无执行机地址 → 平台节点，不登录 / NLP / 有头 / 深度定位开启")
    void defaultsWithoutUserUrl() {
        CaseExecutionConfig config = CaseExecutionConfig.effective(null, false);

        assertThat(config.getDispatchMode()).isEqualTo(CaseExecutionConfig.DISPATCH_PLATFORM);
        assertThat(config.getLoginMethodId()).isEmpty();
        assertThat(config.getExecutionMode()).isEqualTo("NLP");
        assertThat(config.getHeadless()).isFalse();
        assertThat(config.getDeepLocate()).isTrue();
        assertThat(config.getReplanningCycleLimit()).isNull();
        assertThat(config.getParams()).isEmpty();
    }

    @Test
    @DisplayName("无配置默认值：用户配置了执行机地址 → 本地执行")
    void defaultsWithUserUrl() {
        CaseExecutionConfig config = CaseExecutionConfig.effective(null, true);

        assertThat(config.getDispatchMode()).isEqualTo(CaseExecutionConfig.DISPATCH_LOCAL);
    }

    @Test
    @DisplayName("非法 JSON 或空白按未配置处理，返回默认值")
    void invalidJsonFallsBackToDefaults() {
        assertThat(CaseExecutionConfig.parse("{not-json")).isNull();
        assertThat(CaseExecutionConfig.parse("  ")).isNull();

        CaseExecutionConfig config = CaseExecutionConfig.effective("{not-json", true);
        assertThat(config.getDispatchMode()).isEqualTo(CaseExecutionConfig.DISPATCH_LOCAL);
        assertThat(config.getExecutionMode()).isEqualTo("NLP");
        assertThat(config.getHeadless()).isFalse();
        assertThat(config.getDeepLocate()).isTrue();
    }

    @Test
    @DisplayName("已保存配置原样保留，非法字段回退默认；params 保留副本")
    void effectiveMergesSavedConfig() {
        String json = "{\"dispatchMode\":\"local\",\"loginMethodId\":\"lm-1\",\"executionMode\":\"yaml\","
                + "\"headless\":true,\"deepLocate\":false,\"replanningCycleLimit\":7,\"params\":{\"a\":\"v\"}}";
        CaseExecutionConfig config = CaseExecutionConfig.effective(json, false);

        assertThat(config.getDispatchMode()).isEqualTo("LOCAL");
        assertThat(config.getLoginMethodId()).isEqualTo("lm-1");
        assertThat(config.getExecutionMode()).isEqualTo("YAML");
        assertThat(config.getHeadless()).isTrue();
        assertThat(config.getDeepLocate()).isFalse();
        assertThat(config.getReplanningCycleLimit()).isEqualTo(7);
        assertThat(config.getParams()).containsEntry("a", "v");

        Map<String, String> changed = new LinkedHashMap<>();
        changed.put("a", "v");
        CaseExecutionConfig bad = CaseExecutionConfig.effective(
                "{\"dispatchMode\":\"UNKNOWN\",\"executionMode\":\"BAD\",\"replanningCycleLimit\":99,\"params\":{\"a\":\"v\"}}", true);
        assertThat(bad.getDispatchMode()).isEqualTo("LOCAL");
        assertThat(bad.getExecutionMode()).isEqualTo("NLP");
        assertThat(bad.getReplanningCycleLimit()).isNull();
        assertThat(bad.getParams()).isEqualTo(changed);
    }

    @Test
    @DisplayName("计划配置中的执行环境：非空保留，缺省/空白为 null")
    void environmentIdInConfig() {
        CaseExecutionConfig withEnv = CaseExecutionConfig.effective(
                "{\"environmentId\":\" env-1 \"}", false);
        assertThat(withEnv.getEnvironmentId()).isEqualTo("env-1");
        assertThat(CaseExecutionConfig.effective("{\"environmentId\":\"  \"}", false).getEnvironmentId()).isNull();
        assertThat(CaseExecutionConfig.effective("{}", false).getEnvironmentId()).isNull();
    }

    @Test
    @DisplayName("计划串行/并行配置：合法值保留，缺省为 null（调用方按串行默认）")
    void executionConcurrencyInConfig() {
        assertThat(CaseExecutionConfig.effective("{\"executionConcurrency\":\"parallel\"}", false).getExecutionConcurrency())
                .isEqualTo("PARALLEL");
        assertThat(CaseExecutionConfig.effective("{\"executionConcurrency\":\"SERIAL\"}", false).getExecutionConcurrency())
                .isEqualTo("SERIAL");
        assertThat(CaseExecutionConfig.effective("{\"executionConcurrency\":\"BAD\"}", false).getExecutionConcurrency()).isNull();
        assertThat(CaseExecutionConfig.effective("{}", false).getExecutionConcurrency()).isNull();
    }
}
