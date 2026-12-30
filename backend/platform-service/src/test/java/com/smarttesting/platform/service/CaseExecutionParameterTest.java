package com.smarttesting.platform.service;

import com.smarttesting.platform.entity.Environment;
import com.smarttesting.platform.entity.ExecutionRecord;
import com.smarttesting.platform.entity.LoginMethod;
import com.smarttesting.platform.entity.TestCase;
import com.smarttesting.platform.mapper.ExecutionRecordMapper;
import com.smarttesting.platform.model.ExecuteRequest;
import com.smarttesting.platform.model.ExecuteResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 执行链路的参数 / 环境 / 缓存分片接入单测（Mapper 与外部服务 Mock；ParameterService 用真实实现）
 * 覆盖：不含占位符零改动、环境 = 请求指定 > 用例字段 > 无环境、请求环境不属于项目 400、cacheKey 三种取值、分片缓存下发、未解析告警、执行记录快照。
 */
@ExtendWith(MockitoExtension.class)
class CaseExecutionParameterTest {

    @Mock private TestCaseService testCaseService;
    @Mock private LoginMethodService loginMethodService;
    @Mock private ProjectExecutionSettingsService projectExecutionSettingsService;
    @Mock private AiConfigService aiConfigService;
    @Mock private EnvironmentService environmentService;
    @Mock private ExecutionDispatcher executionDispatcher;
    @Spy private ParameterService parameterService = new ParameterService();
    @Mock private CaseContentHasher caseContentHasher;
    @Mock private StepExpander stepExpander;

    @InjectMocks
    private CaseExecutionService service;

    @org.junit.jupiter.api.BeforeEach
    void passthroughLoginResolution() {
        // 本类只关心参数分片：用例直绑账户原样透传（环境默认账户的回退见 CaseExecutionDefaultLoginTest）
        org.mockito.Mockito.lenient().when(environmentService.resolveCaseLoginMethodId(any(), any()))
                .thenAnswer(inv -> inv.getArgument(0));
    }

    private static TestCase tc(String id, String nlp) {
        TestCase t = new TestCase();
        t.setId(id);
        t.setProjectId("p1");
        t.setName("case-" + id);
        t.setExecutionMode("NLP");
        t.setNlp(nlp);
        t.setCacheContent("LEGACY-CACHE");
        return t;
    }

    private static Environment env(String id, String variables) {
        Environment e = new Environment();
        e.setId(id);
        e.setProjectId("p1");
        e.setName("UAT");
        e.setVariables(variables);
        return e;
    }

    private static LoginMethod loginWithPlaceholder() {
        LoginMethod lm = new LoginMethod();
        lm.setId("lm-1");
        lm.setType("local");
        lm.setLoginUrl("${baseUrl}/login");
        lm.setUsername("${adminUser}");
        lm.setPassword("pw");
        return lm;
    }

    @Test
    @DisplayName("不含占位符：params / cacheKey 为空，缓存沿用单列，环境服务不被调用（存量零改动）")
    void noPlaceholder_legacyPath() {
        TestCase t = tc("c1", "点击登录");
        ExecuteRequest req = service.buildExecuteRequest(t, null, null, null);
        assertThat(req.getParams()).isNull();
        assertThat(req.getCacheKey()).isNull();
        assertThat(req.getCacheContent()).isEqualTo("LEGACY-CACHE");
        verify(environmentService, never()).resolveForCase(any(), any(), any());
        verify(testCaseService, never()).getShardedCache(any(), any());
    }

    @Test
    @DisplayName("仅含转义占位符：视为不含占位符")
    void onlyEscaped_legacyPath() {
        ExecuteRequest req = service.buildExecuteRequest(tc("c1", "输入 $${custName}"), null, null, null);
        assertThat(req.getCacheKey()).isNull();
        verify(environmentService, never()).resolveForCase(any(), any(), any());
    }

    @Test
    @DisplayName("用例设了环境（test_cases.environment_id）且请求未指定：cacheKey = env_{id}，params 按用例环境解析，缓存读分片")
    void placeholderWithCaseEnvironment() {
        TestCase t = tc("c1", "输入 ${custName}");
        t.setEnvironmentId("e1");
        when(environmentService.resolveForCase("p1", null, "e1")).thenReturn(env("e1", "{\"custName\":\"李四\"}"));
        when(testCaseService.getShardedCache("c1", "env_e1")).thenReturn("SHARDED-UAT");
        ExecuteRequest req = service.buildExecuteRequest(t, null, null, null);
        assertThat(req.getCacheKey()).isEqualTo("env_e1");
        assertThat(req.getParams()).containsEntry("custName", "李四");
        assertThat(req.getCacheContent()).isEqualTo("SHARDED-UAT");
        // 平台不渲染：下发的仍是原始文本
        assertThat(req.getNlp()).isEqualTo("输入 ${custName}");
    }

    @Test
    @DisplayName("用例未设环境：cacheKey = base，占位符无来源（用例参数已移除，不再回退默认值）")
    void placeholderNoEnvironment() {
        when(environmentService.resolveForCase("p1", null, null)).thenReturn(null);
        List<String> warnings = new ArrayList<>();
        ExecuteRequest req = service.buildExecuteRequest(tc("c1", "输入 ${custName}"), null, null, warnings);
        assertThat(req.getCacheKey()).isEqualTo("base");
        assertThat(req.getParams()).isNull();
        assertThat(req.getCacheContent()).isNull();
        assertThat(warnings).anyMatch(w -> w.contains("未解析占位符") && w.contains("custName"));
    }

    @Test
    @DisplayName("仅登录方式含占位符：同样触发分片，登录字段参与解析")
    void loginPlaceholderTriggersShard() {
        TestCase t = tc("c1", "点击登录");
        t.setLoginMethodId("lm-1");
        t.setEnvironmentId("e1");
        when(loginMethodService.getById("lm-1")).thenReturn(loginWithPlaceholder());
        when(environmentService.resolveForCase("p1", null, "e1")).thenReturn(env("e1", "{\"adminUser\":\"lisi\"}"));
        ExecuteRequest req = service.buildExecuteRequest(t, null, null, null);
        assertThat(req.getCacheKey()).isEqualTo("env_e1");
        assertThat(req.getParams()).containsEntry("adminUser", "lisi");
        // 登录方式不渲染，原样下发（由引擎入口渲染）
        assertThat(req.getLoginMethod().getUsername()).isEqualTo("${adminUser}");
    }

    @Test
    @DisplayName("用例变量：${case.路径} 按用例变量解析，不带前缀的同名引用不回退")
    void caseVariablesResolved() {
        TestCase t = tc("c1", "输入 ${case.订单.编号} ${订单.编号} ${env.baseUrl}");
        t.setCaseVariables("{\"订单\":{\"编号\":\"1001\"}}");
        when(environmentService.resolveForCase("p1", null, null))
                .thenReturn(env("e1", "{\"baseUrl\":\"http://uat\"}"));
        List<String> warnings = new ArrayList<>();
        ExecuteRequest req = service.buildExecuteRequest(t, null, null, warnings);
        assertThat(req.getParams()).containsEntry("case.订单.编号", "1001").containsEntry("env.baseUrl", "http://uat");
        assertThat(req.getParams()).doesNotContainKey("订单.编号");
        assertThat(warnings).anyMatch(w -> w.contains("未解析占位符") && w.contains("订单.编号"));
    }

    @Test
    @DisplayName("登录方式引用用例变量：下发前改为转义形式，执行时原样输出")
    void loginCaseRefNeutralized() {
        TestCase t = tc("c1", "输入 ${case.订单.编号}");
        t.setCaseVariables("{\"订单\":{\"编号\":\"1001\"}}");
        t.setLoginMethodId("lm-1");
        LoginMethod lm = loginWithPlaceholder();
        lm.setUsername("${adminUser}/${case.订单.编号} $${case.原样}");
        when(loginMethodService.getById("lm-1")).thenReturn(lm);
        when(environmentService.resolveForCase("p1", null, null)).thenReturn(env("e1", "{\"adminUser\":\"lisi\"}"));
        List<String> warnings = new ArrayList<>();
        ExecuteRequest req = service.buildExecuteRequest(t, null, null, warnings);
        assertThat(req.getLoginMethod().getUsername()).isEqualTo("${adminUser}/$${case.订单.编号} $${case.原样}");
        assertThat(req.getParams()).containsEntry("adminUser", "lisi").containsEntry("case.订单.编号", "1001");
        assertThat(warnings).anyMatch(w -> w.contains("登录方式引用了用例变量") && w.contains("case.订单.编号"));
    }

    @Test
    @DisplayName("请求指定环境优先于用例字段；不属于用例项目 → IllegalArgumentException（400）")
    void explicitEnvironment() {
        TestCase t = tc("c1", "输入 ${a}");
        t.setEnvironmentId("e1");
        when(environmentService.resolveForCase("p1", "e9", "e1"))
                .thenThrow(new IllegalArgumentException("环境不存在或不属于该项目: e9"));
        assertThatThrownBy(() -> service.buildExecuteRequest(t, null, null, null,
                new CaseExecutionService.ExecutionOptions("e9", null), null))
                .isInstanceOf(IllegalArgumentException.class);

        when(environmentService.resolveForCase("p1", "e2", "e1")).thenReturn(env("e2", "{\"a\":\"v2\"}"));
        ExecuteRequest req = service.buildExecuteRequest(t, null, null, null,
                new CaseExecutionService.ExecutionOptions("e2", null), null);
        assertThat(req.getParams()).containsEntry("a", "v2");
        verify(environmentService).resolveForCase("p1", "e2", "e1");
    }

    @Test
    @DisplayName("执行传入覆盖：留空 / null 不覆盖")
    void overridesApplied() {
        when(environmentService.resolveForCase("p1", null, null)).thenReturn(env("e1", "{\"a\":\"env\"}"));
        ExecuteRequest req = service.buildExecuteRequest(tc("c1", "输入 ${a}"), null, null, null,
                new CaseExecutionService.ExecutionOptions(null, mapOf("a", "override", "b", "")), null);
        assertThat(req.getParams()).containsEntry("a", "override").doesNotContainKey("b");
    }

    @Test
    @DisplayName("未解析占位符：原样下发并记入 warnings，不拦截")
    void unresolvedWarns() {
        when(environmentService.resolveForCase("p1", null, null)).thenReturn(null);
        List<String> warnings = new ArrayList<>();
        ExecuteRequest req = service.buildExecuteRequest(tc("c1", "输入 ${nope}"), null, null, warnings);
        assertThat(req.getNlp()).isEqualTo("输入 ${nope}");
        assertThat(req.getParams()).isNull();
        assertThat(warnings).anyMatch(w -> w.contains("未解析占位符") && w.contains("nope"));
    }

    @Test
    @DisplayName("执行记录写入环境与参数快照（最终解析值）")
    void executionRecordCarriesSnapshot() {
        TestCase t = tc("c1", "输入 ${custName}");
        t.setEnvironmentId("e1");
        when(testCaseService.getById("c1")).thenReturn(t);
        when(environmentService.resolveForCase("p1", null, "e1")).thenReturn(env("e1", "{\"custName\":\"李四\"}"));
        when(executionDispatcher.dispatch(any())).thenReturn("ex1");

        service.execute("c1", null, null, null, null, "NLP", new CaseExecutionService.ExecutionOptions(null, mapOf("custName", "王五")));

        // 环境与参数快照随派发命令交给账本写入
        ArgumentCaptor<ExecutionDispatcher.DispatchCommand> captor = ArgumentCaptor.forClass(ExecutionDispatcher.DispatchCommand.class);
        verify(executionDispatcher).dispatch(captor.capture());
        assertThat(captor.getValue().getParameterContext().getEnvironmentId()).isEqualTo("e1");
        assertThat(captor.getValue().getParameterContext().toSnapshotJson()).contains("\"custName\":\"王五\"");
        assertThat(captor.getValue().getTriggerType()).isEqualTo(ExecutionDispatcher.TRIGGER_SINGLE);
    }

    @Test
    @DisplayName("执行选项里的 Midscene 深度定位 / 重规划次数透传到发给执行机的请求；不传则保持为空")
    void agentTuningPassedToEngine() {
        TestCase t = tc("c1", "点击登录");
        when(testCaseService.getById("c1")).thenReturn(t);
        when(executionDispatcher.dispatch(any())).thenReturn("ex1");

        service.execute("c1", null, null, null, null, "NLP",
                CaseExecutionService.ExecutionOptions.of(null, null, null, true, 5));
        service.execute("c1", null, null, null, null, "NLP", null);

        ArgumentCaptor<ExecutionDispatcher.DispatchCommand> captor = ArgumentCaptor.forClass(ExecutionDispatcher.DispatchCommand.class);
        verify(executionDispatcher, org.mockito.Mockito.times(2)).dispatch(captor.capture());
        ExecuteRequest tuned = captor.getAllValues().get(0).getRequest();
        assertThat(tuned.getDeepLocate()).isTrue();
        assertThat(tuned.getReplanningCycleLimit()).isEqualTo(5);
        ExecuteRequest plain = captor.getAllValues().get(1).getRequest();
        assertThat(plain.getDeepLocate()).isNull();
        assertThat(plain.getReplanningCycleLimit()).isNull();
    }

    private static Map<String, String> mapOf(String... kv) {
        Map<String, String> m = new java.util.LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) m.put(kv[i], kv[i + 1]);
        return m;
    }

    @Test
    @DisplayName("域名解析快照：用例不含占位符时也按执行环境解析并带入 hostMapping")
    void hostMappingSnapshotWithoutPlaceholders() {
        TestCase t = tc("c1", "点击登录");
        t.setEnvironmentId("e1");
        Environment env = env("e1", null);
        env.setHostMapping("{\"test.example.com\":\"10.1.2.3\"}");
        when(environmentService.resolveForCase("p1", null, "e1")).thenReturn(env);
        ExecuteRequest req = service.buildExecuteRequest(t, null, null, null);
        assertThat(req.getHostMapping()).containsEntry("test.example.com", "10.1.2.3");
    }

    @Test
    @DisplayName("域名解析快照：环境未配置映射时不下发 hostMapping")
    void hostMappingAbsentWhenEnvironmentHasNone() {
        TestCase t = tc("c1", "点击登录");
        t.setEnvironmentId("e1");
        when(environmentService.resolveForCase("p1", null, "e1")).thenReturn(env("e1", null));
        assertThat(service.buildExecuteRequest(t, null, null, null).getHostMapping()).isNull();
    }

}
