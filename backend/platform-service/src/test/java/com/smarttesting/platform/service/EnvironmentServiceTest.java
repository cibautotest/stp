package com.smarttesting.platform.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.smarttesting.platform.entity.Environment;
import com.smarttesting.platform.entity.Project;
import com.smarttesting.platform.entity.TestCase;
import com.smarttesting.platform.mapper.EnvironmentMapper;
import com.smarttesting.platform.mapper.ProjectMapper;
import com.smarttesting.platform.mapper.TestCaseMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * EnvironmentService 单测（Mapper 全部 Mock，不连库）
 * 覆盖：创建、重名、变量 key 非法、删除环境时清空用例引用、环境解析（请求指定 > 用例字段 > 无环境，不回退项目当前环境）
 */
@ExtendWith(MockitoExtension.class)
class EnvironmentServiceTest {

    @Mock
    private EnvironmentMapper environmentMapper;

    @Mock
    private ProjectMapper projectMapper;

    @Mock
    private TestCaseMapper testCaseMapper;

    @InjectMocks
    private EnvironmentService environmentService;

    @BeforeEach
    void injectBaseMapper() {
        // ServiceImpl.baseMapper 类型为 BaseMapper，两个 Mapper Mock 类型均可匹配，Mockito 无法按名消歧，显式注入
        ReflectionTestUtils.setField(environmentService, "baseMapper", environmentMapper);
    }

    private static Environment env(String id, String projectId, String name, String baseUrl, String variables) {
        Environment e = new Environment();
        e.setId(id);
        e.setProjectId(projectId);
        e.setName(name);
        e.setBaseUrl(baseUrl);
        e.setVariables(variables);
        return e;
    }

    @Test
    @DisplayName("环境变量顶层名 case / env 是保留名：创建与更新均拒绝")
    void reservedTopLevelNameRejected() {
        when(environmentMapper.selectCount(any())).thenReturn(0L);
        assertThatThrownBy(() -> environmentService.createEnvironment(
                env(null, "p1", "SIT", "http://sit", "{\"case\":{\"x\":\"1\"}}")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("保留名");
        assertThatThrownBy(() -> EnvironmentService.normalizeVariables("{\"env\":\"1\"}"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("保留名");
        // 非顶层不受限制
        assertThat(EnvironmentService.normalizeVariables("{\"订单\":{\"env\":\"1\"}}")).isNotNull();
    }

    @Test
    @DisplayName("创建环境：合法则入库并返回 201 载荷")
    void createOk() {
        when(environmentMapper.selectCount(any())).thenReturn(0L);
        Environment created = environmentService.createEnvironment(
                env(null, "p1", "UAT", "http://test1.uat.com", "{\"adminUser\":\"lisi\"}"));
        assertThat(created.getName()).isEqualTo("UAT");
        verify(environmentMapper).insert(created);
    }

    @Test
    @DisplayName("创建环境：baseUrl 为空被拒绝（variables.baseUrl 可代替 baseUrl 字段）")
    void createRejectsEmptyBaseUrl() {
        when(environmentMapper.selectCount(any())).thenReturn(0L);
        assertThatThrownBy(() -> environmentService.createEnvironment(env(null, "p1", "UAT", null, null)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("baseUrl");
        assertThatThrownBy(() -> environmentService.createEnvironment(env(null, "p1", "UAT", "  ", "{\"adminUser\":\"lisi\"}")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("baseUrl");
        verify(environmentMapper, never()).insert(any());

        Environment viaVariables = environmentService.createEnvironment(
                env(null, "p1", "SIT", null, "{\"baseUrl\":\"https://sit.example.com\"}"));
        assertThat(viaVariables.getVariables()).contains("baseUrl");
        verify(environmentMapper).insert(viaVariables);
    }

    @Test
    @DisplayName("更新环境：合并后 baseUrl 为空被拒绝；仅改名称不触碰 baseUrl 时放行")
    void updateRejectsEmptyBaseUrl() {
        Environment existing = env("e1", "p1", "UAT", "https://uat.example.com", null);
        when(environmentMapper.selectById("e1")).thenReturn(existing);

        Environment rename = env("e1", null, "UAT2", null, null);
        assertThat(environmentService.updateEnvironment(rename).getName()).isEqualTo("UAT2");

        Environment blank = env("e1", null, null, "   ", null);
        assertThatThrownBy(() -> environmentService.updateEnvironment(blank))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("baseUrl");
        verify(environmentMapper, times(1)).updateById(any());
    }

    @Test
    @DisplayName("新增变量：写入顶层变量并保留原有变量；重名 / 变量名非法被拒绝")
    void putVariable() {
        Environment existing = env("e1", "p1", "SIT", "https://sit.example.com", "{\"custName\":\"张三\"}");
        when(environmentMapper.selectById("e1")).thenReturn(existing);

        environmentService.putVariable("e1", "mobile", "13800138000");
        ArgumentCaptor<Environment> saved = ArgumentCaptor.forClass(Environment.class);
        verify(environmentMapper).updateById(saved.capture());
        assertThat(EnvironmentService.variablesOf(saved.getValue()))
                .containsEntry("custName", "张三")
                .containsEntry("mobile", "13800138000");

        assertThatThrownBy(() -> environmentService.putVariable("e1", "custName", "x"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("已存在");
        assertThatThrownBy(() -> environmentService.putVariable("e1", "bad name", "x"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("变量名");
        assertThatThrownBy(() -> environmentService.putVariable("e1", "a.b", "x"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("顶层");

        // 环境原来没有 variables JSON 也能写入
        Environment bare = env("e2", "p1", "UAT", "https://uat.example.com", null);
        when(environmentMapper.selectById("e2")).thenReturn(bare);
        assertThat(EnvironmentService.variablesOf(environmentService.putVariable("e2", "token", "abc")))
                .containsEntry("token", "abc");
    }

    @Test
    @DisplayName("同项目重名被拒绝")
    void duplicateName() {
        when(environmentMapper.selectCount(any())).thenReturn(1L);
        assertThatThrownBy(() -> environmentService.createEnvironment(env(null, "p1", "UAT", null, null)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("UAT");
        verify(environmentMapper, never()).insert(any());
    }

    @Test
    @DisplayName("变量 key 非法被拒绝（禁 . [ ] ( ) 引号等；中文 / 空格 / 全角括号合法）")
    void invalidVariableKey() {
        assertThatThrownBy(() -> environmentService.createEnvironment(
                env(null, "p1", "SIT", null, "{\"a.b\":\"1\"}")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("a.b");
        assertThatThrownBy(() -> environmentService.createEnvironment(
                env(null, "p1", "SIT", null, "{\"贷款(月)\":\"1\"}")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> environmentService.createEnvironment(
                env(null, "p1", "SIT", null, "[1,2]")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("JSON 对象");
    }

    @Test
    @DisplayName("嵌套变量：中文 key、数组、全角括号合法，原样保存")
    void nestedVariablesOk() {
        when(environmentMapper.selectCount(any())).thenReturn(0L);
        String json = "{\"贷款\":[{\"贷款编号\":\"1212\",\"贷款期限（月）\":3333,\"主贷人\":{\"姓名\":\"444\"}}]}";
        Environment created = environmentService.createEnvironment(env(null, "p1", "SIT", "https://sit.example.com", json));
        assertThat(created.getVariables()).contains("贷款编号").contains("主贷人");
        verify(environmentMapper).insert(created);
    }

    @Test
    @DisplayName("嵌套变量：深度超限被拒绝")
    void nestedTooDeep() {
        StringBuilder json = new StringBuilder();
        for (int i = 0; i < 12; i++) json.append("{\"a").append(i).append("\":");
        json.append("1");
        for (int i = 0; i < 12; i++) json.append("}");
        assertThatThrownBy(() -> environmentService.createEnvironment(
                env(null, "p1", "SIT", null, json.toString())))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("嵌套层级");
    }

    @Test
    @DisplayName("变量扁平化：嵌套对象展开为路径，数字值转字符串，variables.baseUrl 优先于 baseUrl 字段")
    void variablesMerge() {
        Map<String, String> vars = EnvironmentService.variablesOf(
                env(null, "p1", "SIT", "http://from-field",
                        "{\"baseUrl\":\"http://from-vars\",\"n\":12,\"贷款\":[{\"贷款编号\":\"1212\",\"主贷人\":{\"姓名\":\"444\"}}]}"));
        assertThat(vars)
                .containsEntry("baseUrl", "http://from-vars")
                .containsEntry("n", "12")
                .containsEntry("贷款[0].贷款编号", "1212")
                .containsEntry("贷款[0].主贷人.姓名", "444");

        Map<String, String> fallback = EnvironmentService.variablesOf(
                env(null, "p1", "SIT", "http://from-field", null));
        assertThat(fallback).containsEntry("baseUrl", "http://from-field");

        assertThat(EnvironmentService.variablesOf(null)).isEmpty();
    }

    @Test
    @DisplayName("删除环境：库中删除，并清空引用它的用例执行环境（及项目当前环境）")
    void deleteClearsProjectReference() {
        environmentService.deleteEnvironment("e1");
        verify(environmentMapper).deleteById("e1");
        @SuppressWarnings("unchecked")
        ArgumentCaptor<UpdateWrapper<Project>> captor = ArgumentCaptor.forClass(UpdateWrapper.class);
        verify(projectMapper).update(any(), captor.capture());
        // MP 的条件参数在渲染 SQL 片段时才惰性写入 paramNameValuePairs
        assertThat(captor.getValue().getSqlSegment()).contains("last_environment_id");
        assertThat(captor.getValue().getSqlSet()).contains("last_environment_id");
        assertThat(captor.getValue().getParamNameValuePairs().values()).contains("e1");

        @SuppressWarnings("unchecked")
        ArgumentCaptor<UpdateWrapper<TestCase>> caseCaptor = ArgumentCaptor.forClass(UpdateWrapper.class);
        verify(testCaseMapper).update(isNull(), caseCaptor.capture());
        assertThat(caseCaptor.getValue().getSqlSegment()).contains("environment_id");
        assertThat(caseCaptor.getValue().getSqlSet()).contains("environment_id");
        assertThat(caseCaptor.getValue().getParamNameValuePairs().values()).contains("e1");
    }

    @Test
    @DisplayName("环境解析：指定环境且属于项目 → 直接使用")
    void resolveExplicit() {
        when(environmentMapper.selectById("e1")).thenReturn(env("e1", "p1", "UAT", null, null));
        assertThat(environmentService.resolveEffective("p1", "e1").getName()).isEqualTo("UAT");
        verify(projectMapper, never()).selectById(any());
    }

    @Test
    @DisplayName("环境解析：指定的环境不存在或不属于项目 → 抛 IllegalArgumentException（Controller 转 400）")
    void resolveExplicitInvalid() {
        when(environmentMapper.selectById("e9")).thenReturn(null);
        assertThatThrownBy(() -> environmentService.resolveEffective("p1", "e9"))
                .isInstanceOf(IllegalArgumentException.class);
        when(environmentMapper.selectById("e2")).thenReturn(env("e2", "p2", "OTHER", null, null));
        assertThatThrownBy(() -> environmentService.resolveEffective("p1", "e2"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("环境解析：未指定 → 无环境（不再回退项目当前环境，项目表不被查询）")
    void resolveNoFallback() {
        assertThat(environmentService.resolveEffective("p1", null)).isNull();
        assertThat(environmentService.resolveEffective("p1", "  ")).isNull();
        verify(projectMapper, never()).selectById(any());
    }

    @Test
    @DisplayName("用例环境解析：请求指定 > 用例字段 > 无环境；用例字段指向已删除的环境 → 按无环境处理")
    void resolveForCase() {
        when(environmentMapper.selectById("e1")).thenReturn(env("e1", "p1", "SIT", null, null));
        when(environmentMapper.selectById("e2")).thenReturn(env("e2", "p1", "UAT", null, null));

        // 用例设了环境 e1，请求未指定 → 用用例自己的环境
        assertThat(environmentService.resolveForCase("p1", null, "e1").getId()).isEqualTo("e1");
        // 请求指定 e2 → 优先于用例字段
        assertThat(environmentService.resolveForCase("p1", "e2", "e1").getId()).isEqualTo("e2");
        // 用例没设环境 → 无环境
        assertThat(environmentService.resolveForCase("p1", null, null)).isNull();
        assertThat(environmentService.resolveForCase("p1", " ", "")).isNull();
        // 用例字段指向已删除的环境 → 无环境（不报错，不阻断执行）
        when(environmentMapper.selectById("e-del")).thenReturn(null);
        assertThat(environmentService.resolveForCase("p1", null, "e-del")).isNull();
        // 全程不回退项目当前环境
        verify(projectMapper, never()).selectById(any());
    }

    @Test
    @DisplayName("用例环境解析：请求指定的环境不存在或不属于项目 → IllegalArgumentException（400）")
    void resolveForCaseRequestedInvalid() {
        when(environmentMapper.selectById("e9")).thenReturn(null);
        assertThatThrownBy(() -> environmentService.resolveForCase("p1", "e9", "e1"))
                .isInstanceOf(IllegalArgumentException.class);
        when(environmentMapper.selectById("e8")).thenReturn(env("e8", "p2", "OTHER", null, null));
        assertThatThrownBy(() -> environmentService.resolveForCase("p1", "e8", null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("保存用例时的环境字段：空 → null；存在且属于项目 → 原样；不存在或跨项目 → IllegalArgumentException")
    void normalizeCaseEnvironment() {
        assertThat(environmentService.normalizeCaseEnvironment("p1", null)).isNull();
        assertThat(environmentService.normalizeCaseEnvironment("p1", "  ")).isNull();
        when(environmentMapper.selectById("e1")).thenReturn(env("e1", "p1", "SIT", null, null));
        assertThat(environmentService.normalizeCaseEnvironment("p1", " e1 ")).isEqualTo("e1");
        when(environmentMapper.selectById("e9")).thenReturn(null);
        assertThatThrownBy(() -> environmentService.normalizeCaseEnvironment("p1", "e9"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("e9");
        when(environmentMapper.selectById("e8")).thenReturn(env("e8", "p2", "OTHER", null, null));
        assertThatThrownBy(() -> environmentService.normalizeCaseEnvironment("p1", "e8"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("设置项目当前环境：写入 last_environment_id；跨项目拒绝；空值清除")
    void setProjectLastEnvironment() {
        when(environmentMapper.selectById("e1")).thenReturn(env("e1", "p1", "UAT", null, null));
        environmentService.setProjectLastEnvironment("p1", "e1");
        @SuppressWarnings("unchecked")
        ArgumentCaptor<UpdateWrapper<Project>> captor = ArgumentCaptor.forClass(UpdateWrapper.class);
        verify(projectMapper).update(isNull(), captor.capture());
        assertThat(captor.getValue().getSqlSegment()).contains("id");
        assertThat(captor.getValue().getParamNameValuePairs().values()).contains("p1").contains("e1");

        when(environmentMapper.selectById("e2")).thenReturn(env("e2", "p2", "OTHER", null, null));
        assertThatThrownBy(() -> environmentService.setProjectLastEnvironment("p1", "e2"))
                .isInstanceOf(IllegalArgumentException.class);

        environmentService.setProjectLastEnvironment("p1", "  ");
        verify(projectMapper, times(2)).update(isNull(), any());
    }

    @Test
    @DisplayName("列表查询按项目过滤（不带 wrapper 以外的查询）")
    void listByProject() {
        environmentService.listByProject("p1");
        ArgumentCaptor<QueryWrapper<Environment>> captor = ArgumentCaptor.forClass(QueryWrapper.class);
        verify(environmentMapper).selectList(captor.capture());
        assertThat(captor.getValue().getSqlSegment()).contains("project_id");
        assertThat(captor.getValue().getParamNameValuePairs().values()).contains("p1");
    }


    @Test
    @DisplayName("域名解析映射校验：规范化域名大小写并拒绝非法 IP / 回环 / 保留名 / 重复域名 / 超上限")
    void normalizeHostMappingValidation() {
        assertThat(EnvironmentService.normalizeHostMapping(null)).isNull();
        assertThat(EnvironmentService.normalizeHostMapping("  ")).isNull();
        assertThat(EnvironmentService.normalizeHostMapping("{}")).isNull();
        assertThat(EnvironmentService.normalizeHostMapping("{\" Test.Example.COM \":\" 10.1.2.3 \"}"))
                .isEqualTo("{\"test.example.com\":\"10.1.2.3\"}");
        assertThatThrownBy(() -> EnvironmentService.normalizeHostMapping("[1]")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> EnvironmentService.normalizeHostMapping("{bad json")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> EnvironmentService.normalizeHostMapping("{\"a.example.com\":100}")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> EnvironmentService.normalizeHostMapping("{\"a.example.com\":\"256.1.1.1\"}"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("IPv4");
        assertThatThrownBy(() -> EnvironmentService.normalizeHostMapping("{\"a.example.com\":\"10.1.1\"}"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> EnvironmentService.normalizeHostMapping("{\"a.example.com\":\"127.0.0.1\"}"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("回环");
        assertThatThrownBy(() -> EnvironmentService.normalizeHostMapping("{\"localhost\":\"10.1.1.1\"}"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("localhost");
        assertThatThrownBy(() -> EnvironmentService.normalizeHostMapping("{\"app.localhost\":\"10.1.1.1\"}"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> EnvironmentService.normalizeHostMapping("{\"host.docker.internal\":\"10.1.1.1\"}"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("host.docker.internal");
        assertThatThrownBy(() -> EnvironmentService.normalizeHostMapping("{\"bad_domain\":\"10.1.1.1\"}"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> EnvironmentService.normalizeHostMapping("{\"A.example.com\":\"10.1.1.1\",\"a.example.com\":\"10.1.1.2\"}"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("重复");
        assertThatThrownBy(() -> EnvironmentService.normalizeHostMapping("{\"a.example.com\":\"10.1.1.1\",\"a.example.com\":\"10.1.1.2\"}"))
                .isInstanceOf(IllegalArgumentException.class);
        StringBuilder many = new StringBuilder("{");
        for (int i = 0; i < 101; i++) {
            if (i > 0) many.append(',');
            many.append("\"h").append(i).append(".example.com\":\"10.1.1.").append(i % 200 + 1).append("\"");
        }
        many.append('}');
        assertThatThrownBy(() -> EnvironmentService.normalizeHostMapping(many.toString()))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("100");
    }

    @Test
    @DisplayName("环境域名解析：保存时规范化，读取时容错过滤非法条目；清空映射显式置空")
    void hostMappingPersistAndClear() {
        when(environmentMapper.selectCount(any())).thenReturn(0L);
        Environment e = env(null, "p1", "SIT", "http://sit.example.com", null);
        e.setHostMapping("{\"Test.Example.com\":\"10.1.2.3\"}");
        Environment created = environmentService.createEnvironment(e);
        assertThat(created.getHostMapping()).isEqualTo("{\"test.example.com\":\"10.1.2.3\"}");
        assertThat(EnvironmentService.hostMappingOf(created)).containsEntry("test.example.com", "10.1.2.3");

        Environment dirty = new Environment();
        dirty.setHostMapping("{\"ok.example.com\":\"10.1.2.3\",\"bad.example.com\":\"127.0.0.1\",\"localhost\":\"10.1.0.1\",\"x.example.com\":100}");
        assertThat(EnvironmentService.hostMappingOf(dirty)).containsOnlyKeys("ok.example.com");
        dirty.setHostMapping("not json");
        assertThat(EnvironmentService.hostMappingOf(dirty)).isEmpty();
        assertThat(EnvironmentService.hostMappingOf(null)).isEmpty();

        Environment existing = env("e1", "p1", "UAT", "https://uat.example.com", null);
        existing.setHostMapping("{\"test.example.com\":\"10.1.2.3\"}");
        when(environmentMapper.selectById("e1")).thenReturn(existing);
        Environment clear = new Environment();
        clear.setId("e1");
        clear.setHostMapping("");
        Environment updated = environmentService.updateEnvironment(clear);
        assertThat(updated.getHostMapping()).isNull();
        verify(environmentMapper).update(isNull(), any(UpdateWrapper.class));

        existing.setHostMapping("{\"test.example.com\":\"10.1.2.3\"}");
        Environment bad = new Environment();
        bad.setId("e1");
        bad.setHostMapping("{\"test.example.com\":\"127.0.0.1\"}");
        assertThatThrownBy(() -> environmentService.updateEnvironment(bad))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("回环");
    }

}
