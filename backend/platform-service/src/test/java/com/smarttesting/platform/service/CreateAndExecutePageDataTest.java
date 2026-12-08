package com.smarttesting.platform.service;

import com.smarttesting.platform.entity.Environment;
import com.smarttesting.platform.mapper.EnvironmentMapper;
import com.smarttesting.platform.mapper.ExecutionRecordMapper;
import com.smarttesting.platform.model.CreateAndExecuteRequest;
import com.smarttesting.platform.model.CreateAndExecuteResponse;
import com.smarttesting.platform.model.ExecuteRequest;
import com.smarttesting.platform.model.ExecuteResponse;
import com.smarttesting.platform.util.VariableSources;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 插件页面数据（midsceneJson）随「创建并执行」写入执行环境的单测（Mapper 与下游服务全部 Mock，不连库）
 */
@ExtendWith(MockitoExtension.class)
class CreateAndExecutePageDataTest {

    @Mock
    private TestCaseService testCaseService;
    @Mock
    private ExecuteServiceGateway executeServiceGateway;
    @Mock
    private ExecuteServiceUrlResolver executeServiceUrlResolver;
    @Mock
    private ExecutionRecordMapper executionRecordMapper;
    @Mock
    private ProjectExecutionSettingsService projectExecutionSettingsService;
    @Mock
    private LoginMethodService loginMethodService;
    @Mock
    private NlpStandardizationService nlpStandardizationService;
    @Mock
    private CaseExecutionService caseExecutionService;
    @Mock
    private EnvironmentMapper environmentMapper;

    @InjectMocks
    private EnvironmentService environmentService;
    @InjectMocks
    private CreateAndExecuteService createAndExecuteService;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(environmentService, "baseMapper", environmentMapper);
        ReflectionTestUtils.setField(createAndExecuteService, "environmentService", environmentService);
    }

    private static Environment environment() {
        Environment e = new Environment();
        e.setId("e1");
        e.setProjectId("p1");
        e.setName("SIT");
        e.setBaseUrl("https://sit.example.com");
        e.setVariables("{\"customer_page\":{\"name\":\"李四\"}}");
        e.setVariableSources("{\"customer_page.name\":\"manual\"}");
        return e;
    }

    private static CreateAndExecuteRequest request(Map<String, Map<String, String>> pageData, String environmentId) {
        CreateAndExecuteRequest r = new CreateAndExecuteRequest();
        r.setProjectId("p1");
        r.setDirectoryId("d1");
        r.setName("插件录制用例");
        r.setNlp("批量填写：输入[客户名称]=${customer_page.name}；输入[手机号]=${customer_page.phone}");
        r.setEnvironmentId(environmentId);
        r.setMidsceneJson(pageData);
        return r;
    }

    @Test
    @DisplayName("页面数据写入用例所选环境并标记为插件录制；已有取值的字段保留原值并返回冲突")
    void pageDataWrittenIntoEnvironment() {
        when(environmentMapper.selectById("e1")).thenReturn(environment());
        when(nlpStandardizationService.standardize(anyString())).thenReturn(null);
        when(executeServiceUrlResolver.resolve(any(), anyString())).thenReturn("http://localhost:3001");
        ExecuteResponse exec = new ExecuteResponse();
        exec.setExecutionId("x1");
        when(executeServiceGateway.asyncExecute(anyString(), any())).thenReturn(exec);
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("name", "张三");
        fields.put("phone", "13800138000");
        Map<String, Map<String, String>> data = new LinkedHashMap<>();
        data.put("customer_page", fields);

        CreateAndExecuteResponse response = createAndExecuteService.createAndExecute(request(data, "e1"), null);

        assertThat(response.isSuccess()).isTrue();
        assertThat(response.getPageDataConflicts()).containsExactly("customer_page.name");
        ArgumentCaptor<Environment> saved = ArgumentCaptor.forClass(Environment.class);
        verify(environmentMapper).updateById(saved.capture());
        assertThat(EnvironmentService.variablesOf(saved.getValue()))
                .containsEntry("customer_page.name", "李四")
                .containsEntry("customer_page.phone", "13800138000");
        assertThat(VariableSources.parse(saved.getValue().getVariableSources()))
                .containsEntry("customer_page.name", "manual")
                .containsEntry("customer_page.phone", "plugin");
    }

    @Test
    @DisplayName("带了页面数据但没选执行环境：拒绝，不创建用例")
    void pageDataRequiresEnvironment() {
        Map<String, Map<String, String>> data = Map.of("customer_page", Map.of("name", "张三"));

        assertThatThrownBy(() -> createAndExecuteService.createAndExecute(request(data, null), null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("执行环境");
        verify(testCaseService, never()).save(any());
    }

    @Test
    @DisplayName("没有页面数据：不触碰环境")
    void noPageDataLeavesEnvironmentAlone() {
        when(nlpStandardizationService.standardize(anyString())).thenReturn(null);
        when(executeServiceUrlResolver.resolve(any(), anyString())).thenReturn("http://localhost:3001");
        ExecuteResponse exec = new ExecuteResponse();
        exec.setExecutionId("x1");
        when(executeServiceGateway.asyncExecute(anyString(), any())).thenReturn(exec);

        CreateAndExecuteResponse response = createAndExecuteService.createAndExecute(request(null, null), null);

        assertThat(response.getPageDataConflicts()).isEmpty();
        verify(environmentMapper, never()).updateById(any());
    }
}
