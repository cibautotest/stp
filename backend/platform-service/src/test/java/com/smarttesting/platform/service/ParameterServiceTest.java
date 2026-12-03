package com.smarttesting.platform.service;

import com.smarttesting.platform.entity.Environment;
import com.smarttesting.platform.service.ParameterService.Resolution;
import com.smarttesting.platform.util.VariablePath;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

/**
 * 参数解析优先级单测：执行传入 > 环境变量（用例默认值层已移除）。
 * 用例与 execute-service 侧渲染样例配合，覆盖 nested-variable-paths design D3 / D4 的场景。
 */
@ExtendWith(MockitoExtension.class)
class ParameterServiceTest {

    private static final Map<String, String> ENV = Map.of(
            "custName", "李四",
            "adminUser", "zhangsan",
            "baseUrl", "http://uat",
            "贷款[0].贷款编号", "1212");

    private static List<String> text(String s) {
        return Collections.singletonList(s);
    }

    private static Resolution resolve(Map<String, String> overrides, List<String> texts) {
        return ParameterService.resolve(overrides, ENV, texts);
    }

    @Test
    @DisplayName("执行传入覆盖环境变量")
    void overrideWins() {
        Resolution r = resolve(Map.of("custName", "王五"), text("输入 ${custName}"));
        assertThat(r.getValues()).containsEntry("custName", "王五");
        assertThat(r.getSources()).containsEntry("custName", "override");
    }

    @Test
    @DisplayName("环境变量命中")
    void envWins() {
        Resolution r = resolve(null, text("输入 ${custName}"));
        assertThat(r.getValues()).containsEntry("custName", "李四");
        assertThat(r.getSources()).containsEntry("custName", "env");
    }

    @Test
    @DisplayName("嵌套路径占位符按扁平表取值")
    void nestedPath() {
        Resolution r = resolve(null, text("输入 ${贷款[0].贷款编号}"));
        assertThat(r.getValues()).containsEntry("贷款[0].贷款编号", "1212");
        assertThat(r.getUnresolved()).isEmpty();
    }

    @Test
    @DisplayName("请求传入空字符串 / null 视为未传入")
    void blankOverrideIgnored() {
        Map<String, String> overrides = new java.util.HashMap<>();
        overrides.put("custName", "");
        overrides.put("adminUser", null);
        Resolution r = resolve(overrides, text("${custName} ${adminUser}"));
        assertThat(r.getValues()).containsEntry("custName", "李四").containsEntry("adminUser", "zhangsan");
        assertThat(r.getSources()).containsEntry("custName", "env");
    }

    @Test
    @DisplayName("未声明的变量可以引用环境变量")
    void undeclaredUsesEnv() {
        Resolution r = resolve(null, text("${adminUser} ${baseUrl}/order"));
        assertThat(r.getValues()).containsEntry("adminUser", "zhangsan").containsEntry("baseUrl", "http://uat");
        assertThat(r.getUnresolved()).isEmpty();
    }

    @Test
    @DisplayName("无来源的占位符进入 unresolved 并带原因（不再回退用例默认值）")
    void unresolved() {
        Resolution r = resolve(null, text("输入 ${nope}"));
        assertThat(r.getUnresolved()).containsExactly("nope");
        assertThat(r.getValues()).doesNotContainKey("nope");
        assertThat(r.getUnresolvedReasons()).containsEntry("nope", VariablePath.REASON_MISSING);
    }

    @Test
    @DisplayName("路径语法非法：进入 unresolved，原因含语法说明")
    void syntaxInvalid() {
        Resolution r = resolve(null, text("输入 ${贷款[01].贷款编号}"));
        assertThat(r.getUnresolved()).containsExactly("贷款[01].贷款编号");
        assertThat(r.getUnresolvedReasons().get("贷款[01].贷款编号")).startsWith(VariablePath.REASON_SYNTAX);
    }

    @Test
    @DisplayName("转义占位符不参与解析")
    void escapeIgnored() {
        Resolution r = resolve(null, text("输入 $${custName}"));
        assertThat(r.getUnresolved()).isEmpty();
        assertThat(r.getValues()).isEmpty();
        Resolution r2 = resolve(null, text("输入 $${nope}"));
        assertThat(r2.getValues()).isEmpty();
        assertThat(r2.getUnresolved()).isEmpty();
    }

    @Test
    @DisplayName("解析链各级取值：override / env 两级分别给出")
    void levels() {
        Resolution r = resolve(Map.of("custName", "王五"), text("${custName}"));
        Map<String, String> level = r.getLevels().get("custName");
        assertThat(level).containsEntry("override", "王五").containsEntry("env", "李四");
    }

    @Test
    @DisplayName("空输入安全")
    void nullSafe() {
        Resolution r = ParameterService.resolve(null, null, null);
        assertThat(r.getValues()).isEmpty();
        assertThat(r.getUnresolved()).isEmpty();
        assertThat(ParameterService.resolve(null, Map.of(), List.of("x")).getValues()).isEmpty();
    }

    @Test
    @DisplayName("sanitizeOverrides：去空串与 null，key 去空格")
    void sanitize() {
        Map<String, String> raw = new java.util.LinkedHashMap<>();
        raw.put(" a ", "1");
        raw.put("b", "");
        raw.put("c", null);
        assertThat(ParameterService.sanitizeOverrides(raw)).containsOnlyKeys("a");
    }

    @Test
    @DisplayName("resolveForProject：按指定环境解析并带环境信息")
    void resolveForProjectUsesEnvironment() {
        Environment env = new Environment();
        env.setId("e1");
        env.setName("UAT");
        env.setVariables("{\"custName\":\"李四\",\"贷款\":[{\"贷款编号\":\"1212\"}]}");
        when(environmentService.resolveEffective("p1", null)).thenReturn(env);

        Resolution r = parameterService.resolveForProject("p1", null, Map.of(), text("输入 ${custName} ${贷款[0].贷款编号}"));

        assertThat(r.getEnvironmentId()).isEqualTo("e1");
        assertThat(r.getEnvironmentName()).isEqualTo("UAT");
        assertThat(r.getValues()).containsEntry("custName", "李四").containsEntry("贷款[0].贷款编号", "1212");
    }

    @Test
    @DisplayName("resolveForProject：无环境时占位符无值，环境字段为空")
    void resolveForProjectNoEnvironment() {
        when(environmentService.resolveEffective(eq("p1"), any())).thenReturn(null);
        Resolution r = parameterService.resolveForProject("p1", " ", null, text("${custName}"));
        assertThat(r.getEnvironmentId()).isNull();
        assertThat(r.getValues()).isEmpty();
        assertThat(r.getUnresolved()).containsExactly("custName");
    }

    @Mock
    private EnvironmentService environmentService;

    @InjectMocks
    private ParameterService parameterService;
}
