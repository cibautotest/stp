package com.smarttesting.platform.service;

import com.smarttesting.platform.entity.TestCase;
import com.smarttesting.platform.model.ExecuteRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 用例执行配置落地单测：保存的执行配置在未显式传参的执行入口生效（模式 / 有头 / 定位精度 / 登录 / 执行方式 / 参数覆盖）。
 */
@ExtendWith(MockitoExtension.class)
class CaseExecutionConfigExecutionTest {

    @Mock private TestCaseService testCaseService;
    @Mock private LoginMethodService loginMethodService;
    @Mock private ProjectExecutionSettingsService projectExecutionSettingsService;
    @Mock private AiConfigService aiConfigService;
    @Mock private EnvironmentService environmentService;
    @Mock private ExecutionDispatcher executionDispatcher;
    @Mock private CaseContentHasher caseContentHasher;
    @Mock private StepExpander stepExpander;

    @InjectMocks
    private CaseExecutionService service;

    private static TestCase testCase(String executionConfig) {
        TestCase tc = new TestCase();
        tc.setId("c1");
        tc.setProjectId("p1");
        tc.setName("用例-1");
        tc.setExecutionMode("NLP");
        tc.setNlp("点击查询");
        tc.setLoginMethodId("lm-bound");
        tc.setExecutionConfig(executionConfig);
        return tc;
    }

    @Test
    @DisplayName("已保存执行配置：未显式传参时生效（登录不登录、NLP、有头、深度定位、重规划次数、执行方式）")
    void executeAppliesSavedExecutionConfig() {
        String config = "{\"dispatchMode\":\"LOCAL\",\"loginMethodId\":\"\",\"executionMode\":\"NLP\","
                + "\"headless\":false,\"deepLocate\":true,\"replanningCycleLimit\":7,\"params\":{\"a\":\"v\"}}";
        when(testCaseService.getById("c1")).thenReturn(testCase(config));
        when(executionDispatcher.dispatch(any())).thenReturn("ex1");

        service.execute("c1", null, null, null, 7L, null, null);

        ArgumentCaptor<ExecutionDispatcher.DispatchCommand> captor =
                ArgumentCaptor.forClass(ExecutionDispatcher.DispatchCommand.class);
        verify(executionDispatcher).dispatch(captor.capture());
        ExecutionDispatcher.DispatchCommand command = captor.getValue();
        ExecuteRequest request = command.getRequest();
        assertThat(request.getExecutionMode()).isEqualTo("NLP");
        assertThat(request.getHeadless()).isFalse();
        assertThat(request.getDeepLocate()).isTrue();
        assertThat(request.getReplanningCycleLimit()).isEqualTo(7);
        // 配置里登录账户为空串 = 不登录，覆盖用例绑定账户，不注入登录负载
        assertThat(request.getLoginMethod()).isNull();
        assertThat(command.getDispatchMode()).isEqualTo("LOCAL");
        assertThat(command.isCaseExecution()).isTrue();
        // 保存的参数覆盖随执行下发给参数解析（无占位符时不会进入解析，但配置对象已进入选项）
        assertThat(command.getParameterContext()).isNotNull();
        // 报告执行配置快照：本次生效的配置随预创建报告落库
        assertThat(command.getExecutionConfig())
                .contains("\"dispatchMode\":\"LOCAL\"")
                .contains("\"executionMode\":\"NLP\"")
                .contains("\"headless\":false")
                .contains("\"deepLocate\":true")
                .contains("\"replanningCycleLimit\":7")
                .contains("\"a\":\"v\"");
    }

    @Test
    @DisplayName("测试计划执行配置：计划有配置时覆盖用例自己的执行配置（模式/无头/定位/登录/执行方式）")
    void planExecutionConfigOverridesCaseConfig() {
        String caseConfig = "{\"dispatchMode\":\"PLATFORM\",\"loginMethodId\":\"lm-case\",\"executionMode\":\"NLP\","
                + "\"headless\":false,\"deepLocate\":true,\"replanningCycleLimit\":3}";
        String planConfig = "{\"dispatchMode\":\"LOCAL\",\"loginMethodId\":\"\",\"executionMode\":\"YAML\","
                + "\"headless\":true,\"deepLocate\":false,\"replanningCycleLimit\":9}";
        TestCase tc = testCase(caseConfig);
        tc.setYamlFlow("tasks: []");
        when(testCaseService.getById("c1")).thenReturn(tc);
        when(executionDispatcher.dispatch(any())).thenReturn("ex1");

        service.executeWithReport("c1", null, "b1", null, 7L, null,
                CaseExecutionService.ExecutionOptions.of(null, null), "plan-1", 1, 1L, 2L, "manual", planConfig);

        ArgumentCaptor<ExecutionDispatcher.DispatchCommand> captor =
                ArgumentCaptor.forClass(ExecutionDispatcher.DispatchCommand.class);
        verify(executionDispatcher).dispatch(captor.capture());
        ExecutionDispatcher.DispatchCommand command = captor.getValue();
        ExecuteRequest request = command.getRequest();
        assertThat(request.getExecutionMode()).isEqualTo("YAML");
        assertThat(request.getHeadless()).isTrue();
        assertThat(request.getDeepLocate()).isFalse();
        assertThat(request.getReplanningCycleLimit()).isEqualTo(9);
        assertThat(request.getLoginMethod()).isNull();
        assertThat(command.getDispatchMode()).isEqualTo("LOCAL");
        assertThat(command.getPlanReportId()).isEqualTo(2L);
        // 计划未显式配置串行/并行 → 默认串行
        assertThat(request.getExecutionConcurrency()).isEqualTo("SERIAL");
        assertThat(request.getSerialGroupKey()).isEqualTo("b1");
        assertThat(command.getExecutionConfig())
                .contains("\"dispatchMode\":\"LOCAL\"")
                .contains("\"executionMode\":\"YAML\"")
                .contains("\"headless\":true")
                .contains("\"deepLocate\":false")
                .contains("\"replanningCycleLimit\":9")
                .contains("\"executionConcurrency\":\"SERIAL\"");
    }

    @Test
    @DisplayName("测试计划配置并行：请求标记 PARALLEL 且不设置串行分组键")
    void planParallelConfig() {
        String planConfig = "{\"executionMode\":\"NLP\",\"executionConcurrency\":\"PARALLEL\"}";
        when(testCaseService.getById("c1")).thenReturn(testCase(null));
        when(executionDispatcher.dispatch(any())).thenReturn("ex1");

        service.executeWithReport("c1", null, "b2", null, 7L, null,
                CaseExecutionService.ExecutionOptions.of(null, null), "plan-1", 1, 1L, 2L, "manual", planConfig);

        ArgumentCaptor<ExecutionDispatcher.DispatchCommand> captor =
                ArgumentCaptor.forClass(ExecutionDispatcher.DispatchCommand.class);
        verify(executionDispatcher).dispatch(captor.capture());
        ExecuteRequest request = captor.getValue().getRequest();
        assertThat(request.getExecutionConcurrency()).isEqualTo("PARALLEL");
        assertThat(request.getSerialGroupKey()).isNull();
    }

    @Test
    @DisplayName("测试计划无执行配置：沿用用例自己的执行配置")
    void planWithoutConfigUsesCaseConfig() {
        String caseConfig = "{\"dispatchMode\":\"LOCAL\",\"loginMethodId\":\"\",\"executionMode\":\"NLP\","
                + "\"headless\":false,\"deepLocate\":true,\"replanningCycleLimit\":7}";
        when(testCaseService.getById("c1")).thenReturn(testCase(caseConfig));
        when(executionDispatcher.dispatch(any())).thenReturn("ex1");

        service.executeWithReport("c1", null, "b1", null, 7L, null,
                CaseExecutionService.ExecutionOptions.of(null, null), "plan-1", 1, 1L, 2L, "manual", null);

        ArgumentCaptor<ExecutionDispatcher.DispatchCommand> captor =
                ArgumentCaptor.forClass(ExecutionDispatcher.DispatchCommand.class);
        verify(executionDispatcher).dispatch(captor.capture());
        assertThat(captor.getValue().getRequest().getHeadless()).isFalse();
        assertThat(captor.getValue().getRequest().getReplanningCycleLimit()).isEqualTo(7);
        assertThat(captor.getValue().getDispatchMode()).isEqualTo("LOCAL");
    }

    @Test
    @DisplayName("显式传入项优先于已保存配置（本次可覆盖登录与执行方式）")
    void explicitOptionsOverrideSavedConfig() {
        String config = "{\"dispatchMode\":\"LOCAL\",\"loginMethodId\":\"lm-saved\",\"headless\":false}";
        when(testCaseService.getById("c1")).thenReturn(testCase(config));
        when(executionDispatcher.dispatch(any())).thenReturn("ex1");

        service.execute("c1", null, null, true, 7L, "NLP",
                CaseExecutionService.ExecutionOptions.of(null, null, "", null, null, "PLATFORM"));

        ArgumentCaptor<ExecutionDispatcher.DispatchCommand> captor =
                ArgumentCaptor.forClass(ExecutionDispatcher.DispatchCommand.class);
        verify(executionDispatcher).dispatch(captor.capture());
        assertThat(captor.getValue().getRequest().getHeadless()).isTrue();
        assertThat(captor.getValue().getDispatchMode()).isEqualTo("PLATFORM");
    }

    @Test
    @DisplayName("mergeExecutionConfig：无配置且无显式选项返回 null；配置参数与选项互补")
    void mergeExecutionConfigRules() {
        assertThat(CaseExecutionService.mergeExecutionConfig(null, null)).isNull();

        com.smarttesting.platform.model.CaseExecutionConfig config = new com.smarttesting.platform.model.CaseExecutionConfig();
        config.setDispatchMode("LOCAL");
        config.setLoginMethodId("");
        config.setDeepLocate(true);
        Map<String, String> params = new LinkedHashMap<>();
        params.put("a", "v");
        config.setParams(params);

        CaseExecutionService.ExecutionOptions merged = CaseExecutionService.mergeExecutionConfig(
                CaseExecutionService.ExecutionOptions.of(null, null, "lm-explicit", false, 3), config);
        assertThat(merged).isNotNull();
        assertThat(merged.getLoginMethodId()).isEqualTo("lm-explicit");
        assertThat(merged.getDeepLocate()).isFalse();
        assertThat(merged.getReplanningCycleLimit()).isEqualTo(3);
        assertThat(merged.getDispatchMode()).isEqualTo("LOCAL");
        assertThat(merged.getParamOverrides()).containsEntry("a", "v");
    }
}
