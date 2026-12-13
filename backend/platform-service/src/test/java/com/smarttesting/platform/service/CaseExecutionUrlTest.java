package com.smarttesting.platform.service;

import com.smarttesting.platform.entity.LoginMethod;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 执行下发中的目标地址解析与登录启停判断单测（纯函数，无 DB / Spring 上下文）
 * 覆盖点：用例地址优先、回退 YAML 提取、两者都为空、enabled 缺省语义
 */
class CaseExecutionUrlTest {

    private static final String YAML = "web:\n  url: https://yaml.example.com/page\n  timeout: 600000\ntasks:\n  - name: t\n    flow: []\n";

    @Test
    @DisplayName("用例测试地址优先于环境地址与 YAML 中的 web.url")
    void caseUrlWins() {
        assertThat(CaseExecutionService.resolveTargetUrl("https://case.example.com/home", "https://env.example.com", YAML))
                .isEqualTo("https://case.example.com/home");
        assertThat(CaseExecutionService.resolveTargetUrl("https://case.example.com/home", null, YAML))
                .isEqualTo("https://case.example.com/home");
    }

    @Test
    @DisplayName("用例地址为空且环境有 baseUrl → 下发 ${baseUrl} 占位符（由引擎按环境渲染）")
    void fallbackToEnvBaseUrl() {
        assertThat(CaseExecutionService.resolveTargetUrl(null, "https://env.example.com", YAML))
                .isEqualTo("${baseUrl}");
        assertThat(CaseExecutionService.resolveTargetUrl("   ", " https://env.example.com ", null))
                .isEqualTo("${baseUrl}");
    }

    @Test
    @DisplayName("用例地址与环境 baseUrl 都为空 → 回退 YAML 提取")
    void fallbackToYaml() {
        assertThat(CaseExecutionService.resolveTargetUrl(null, null, YAML))
                .isEqualTo("https://yaml.example.com/page");
        assertThat(CaseExecutionService.resolveTargetUrl(null, "   ", YAML))
                .isEqualTo("https://yaml.example.com/page");
    }

    @Test
    @DisplayName("用例地址为空白字符串时同样回退")
    void blankCaseUrlFallback() {
        assertThat(CaseExecutionService.resolveTargetUrl("   ", null, YAML))
                .isEqualTo("https://yaml.example.com/page");
    }

    @Test
    @DisplayName("用例地址、环境地址与 YAML 都为空时返回 null")
    void bothEmpty() {
        assertThat(CaseExecutionService.resolveTargetUrl(null, null, null)).isNull();
        assertThat(CaseExecutionService.resolveTargetUrl("", "", "tasks: []\n")).isNull();
    }

    @Test
    @DisplayName("登录方式 enabled 缺省视为启用，0 视为禁用")
    void loginEnabledSemantic() {
        LoginMethod m = new LoginMethod();

        m.setEnabled(null);
        assertThat(CaseExecutionService.isLoginEnabled(m)).isTrue();

        m.setEnabled(1);
        assertThat(CaseExecutionService.isLoginEnabled(m)).isTrue();

        m.setEnabled(0);
        assertThat(CaseExecutionService.isLoginEnabled(m)).isFalse();

        assertThat(CaseExecutionService.isLoginEnabled(null)).isFalse();
    }
}
