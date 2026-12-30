package com.smarttesting.platform.service;

import com.smarttesting.platform.entity.LoginMethod;
import com.smarttesting.platform.entity.TestCase;
import com.smarttesting.platform.model.ExecuteRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.ArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 用例执行链路的登录账户解析（environment-default-login）：
 * 用例直绑账户 > 所属环境默认账户 > 无登录。Service 全部 Mock，不连库。
 */
@ExtendWith(MockitoExtension.class)
class CaseExecutionDefaultLoginTest {

    @InjectMocks
    private CaseExecutionService service;

    @Mock
    private TestCaseService testCaseService;

    @Mock
    private LoginMethodService loginMethodService;

    @Mock
    private EnvironmentService environmentService;

    @Mock
    private ProjectExecutionSettingsService projectExecutionSettingsService;

    @Mock
    private AiConfigService aiConfigService;

    @Mock
    private CaseContentHasher caseContentHasher;

    @Mock
    private StepExpander stepExpander;

    @Test
    @DisplayName("平台配置了执行模型 → 随执行请求下发")
    void carriesExecutionModel() {
        ExecuteRequest.ExecutionModel model = new ExecuteRequest.ExecutionModel(
                "https://exec.example.com/v1", "sk-exec", "qwen3-vl-plus", "qwen3-vl");
        org.mockito.Mockito.when(aiConfigService.resolveExecutionModel()).thenReturn(model);

        ExecuteRequest request = service.buildExecuteRequest(testCase(null, null), null, null, new ArrayList<>());

        assertThat(request.getExecutionModel()).isEqualTo(model);
    }

    @Test
    @DisplayName("平台未配置执行模型 → 执行请求不带 executionModel")
    void noExecutionModel() {
        ExecuteRequest request = service.buildExecuteRequest(testCase(null, null), null, null, new ArrayList<>());

        assertThat(request.getExecutionModel()).isNull();
    }

    private static TestCase testCase(String loginMethodId, String environmentId) {
        TestCase tc = new TestCase();
        tc.setId("3001");
        tc.setName("用例-3001");
        tc.setProjectId("p1");
        tc.setExecutionMode("NLP");
        tc.setNlp("在首页查询贷款余额");
        tc.setLoginMethodId(loginMethodId);
        tc.setEnvironmentId(environmentId);
        return tc;
    }

    private static LoginMethod localLogin(String id) {
        LoginMethod lm = new LoginMethod();
        lm.setId(id);
        lm.setType("local");
        lm.setLoginUrl("https://sit.example.com/login");
        lm.setUsername("tester");
        lm.setPassword("pw");
        return lm;
    }

    @Test
    @DisplayName("用例未直绑账户、所属环境有默认账户 → 注入环境默认账户执行登录阶段")
    void fallsBackToEnvironmentDefault() {
        when(environmentService.resolveCaseLoginMethodId(null, "env-1")).thenReturn("lm-env");
        when(loginMethodService.getById("lm-env")).thenReturn(localLogin("lm-env"));

        ExecuteRequest request = service.buildExecuteRequest(testCase(null, "env-1"), null, null, new ArrayList<>());

        assertThat(request.getLoginMethod()).isNotNull();
        assertThat(request.getLoginMethod().getId()).isEqualTo("lm-env");
        verify(environmentService).resolveCaseLoginMethodId(null, "env-1");
    }

    @Test
    @DisplayName("用例直绑账户优先于环境默认账户")
    void caseBindingWins() {
        when(environmentService.resolveCaseLoginMethodId("lm-case", "env-1")).thenReturn("lm-case");
        when(loginMethodService.getById("lm-case")).thenReturn(localLogin("lm-case"));

        ExecuteRequest request = service.buildExecuteRequest(testCase("lm-case", "env-1"), null, null, new ArrayList<>());

        assertThat(request.getLoginMethod().getId()).isEqualTo("lm-case");
        verify(loginMethodService, never()).getById("lm-env");
    }

    @Test
    @DisplayName("未直绑且环境无默认账户 → 不注入登录负载")
    void noDefaultNoLogin() {
        when(environmentService.resolveCaseLoginMethodId(null, "env-1")).thenReturn(null);

        ExecuteRequest request = service.buildExecuteRequest(testCase(null, "env-1"), null, null, new ArrayList<>());

        assertThat(request.getLoginMethod()).isNull();
        verify(loginMethodService, never()).getById(any());
    }

    @Test
    @DisplayName("本次执行临时指定账户 → 用它登录；不改用例绑定，也不走默认解析")
    void overrideUsesGivenAccount() {
        when(loginMethodService.getById("lm-temp")).thenReturn(localLogin("lm-temp"));

        ExecuteRequest request = service.buildExecuteRequest(testCase("lm-case", "env-1"), null, null, new ArrayList<>(),
                CaseExecutionService.ExecutionOptions.of(null, null, "lm-temp"), null);

        assertThat(request.getLoginMethod().getId()).isEqualTo("lm-temp");
        verify(environmentService, never()).resolveCaseLoginMethodId(any(), any());
    }

    @Test
    @DisplayName("本次执行临时指定“不登录” → 不注入登录负载")
    void overrideNoneSkipsLogin() {
        ExecuteRequest request = service.buildExecuteRequest(testCase("lm-case", "env-1"), null, null, new ArrayList<>(),
                CaseExecutionService.ExecutionOptions.of(null, null, ""), null);

        assertThat(request.getLoginMethod()).isNull();
        verify(loginMethodService, never()).getById(any());
        verify(environmentService, never()).resolveCaseLoginMethodId(any(), any());
    }

    @Test
    @DisplayName("临时指定的账户不存在或不属于当前项目 → 拒绝执行")
    void overrideRejectsUnknownOrForeignAccount() {
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.buildExecuteRequest(testCase(null, "env-1"), null, null,
                new ArrayList<>(), CaseExecutionService.ExecutionOptions.of(null, null, "lm-missing"), null))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("登录账户不存在");

        LoginMethod foreign = localLogin("lm-foreign");
        foreign.setProjectId("p-other");
        when(loginMethodService.getById("lm-foreign")).thenReturn(foreign);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.buildExecuteRequest(testCase(null, "env-1"), null, null,
                new ArrayList<>(), CaseExecutionService.ExecutionOptions.of(null, null, "lm-foreign"), null))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("不属于当前项目");
    }

    @Test
    @DisplayName("登录方式在平台存有缓存内容 → 随执行请求下发给执行端")
    void carriesLoginCacheContent() {
        LoginMethod lm = localLogin("lm-case");
        lm.setCacheContent("cache: yaml");
        when(environmentService.resolveCaseLoginMethodId("lm-case", "env-1")).thenReturn("lm-case");
        when(loginMethodService.getById("lm-case")).thenReturn(lm);

        ExecuteRequest request = service.buildExecuteRequest(testCase("lm-case", "env-1"), null, null, new ArrayList<>());

        assertThat(request.getLoginMethod().getCacheContent()).isEqualTo("cache: yaml");
    }

    @Test
    @DisplayName("登录方式没有缓存内容 → 不下发 cacheContent")
    void noLoginCacheContent() {
        when(environmentService.resolveCaseLoginMethodId("lm-case", "env-1")).thenReturn("lm-case");
        when(loginMethodService.getById("lm-case")).thenReturn(localLogin("lm-case"));

        ExecuteRequest request = service.buildExecuteRequest(testCase("lm-case", "env-1"), null, null, new ArrayList<>());

        assertThat(request.getLoginMethod()).isNotNull();
        assertThat(request.getLoginMethod().getCacheContent()).isNull();
    }
}
