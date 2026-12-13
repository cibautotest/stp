package com.smarttesting.platform.service;

import com.smarttesting.platform.entity.Environment;
import com.smarttesting.platform.mapper.EnvironmentMapper;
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
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 环境变量来源（手工 / 导入 / 插件录制）单测（Mapper 全部 Mock，不连库）
 */
@ExtendWith(MockitoExtension.class)
class EnvironmentVariableSourceTest {

    @Mock
    private EnvironmentMapper environmentMapper;

    @InjectMocks
    private EnvironmentService environmentService;

    @BeforeEach
    void setUp() {
        // ServiceImpl.baseMapper 类型为 BaseMapper，Mockito 无法按名消歧，显式注入
        ReflectionTestUtils.setField(environmentService, "baseMapper", environmentMapper);
    }

    private static Environment env(String id, String variables, String sources) {
        Environment e = new Environment();
        e.setId(id);
        e.setProjectId("p1");
        e.setName("SIT");
        e.setBaseUrl("https://sit.example.com");
        e.setVariables(variables);
        e.setVariableSources(sources);
        return e;
    }

    private Environment captured() {
        ArgumentCaptor<Environment> captor = ArgumentCaptor.forClass(Environment.class);
        verify(environmentMapper).updateById(captor.capture());
        return captor.getValue();
    }

    @Test
    @DisplayName("新增变量时记录来源")
    void putVariableRecordsSource() {
        when(environmentMapper.selectById("e1")).thenReturn(env("e1", "{\"custName\":\"张三\"}", "{\"custName\":\"import\"}"));

        environmentService.putVariable("e1", "mobile", "13800138000", VariableSources.PLUGIN);

        assertThat(VariableSources.parse(captured().getVariableSources()))
                .containsEntry("custName", "import")
                .containsEntry("mobile", "plugin");
    }

    @Test
    @DisplayName("插件页面数据：按命名空间写入变量并标记来源，返回与环境已有取值冲突的字段")
    void putPageDataWritesNamespacedVariables() {
        when(environmentMapper.selectById("e1")).thenReturn(
                env("e1", "{\"customer_page\":{\"name\":\"李四\"},\"other\":\"x\"}", "{\"customer_page.name\":\"manual\",\"other\":\"import\"}"));
        Map<String, String> data = new LinkedHashMap<>();
        data.put("name", "张三");
        data.put("phone", "13800138000");

        EnvironmentService.PageDataImport result = environmentService.putPageData("e1", "customer_page", data);

        assertThat(result.getConflicts()).containsExactly("name");
        assertThat(result.getAdded()).containsExactly("customer_page.phone");
        Environment saved = captured();
        assertThat(EnvironmentService.variablesOf(saved))
                .containsEntry("customer_page.name", "李四")
                .containsEntry("customer_page.phone", "13800138000")
                .containsEntry("other", "x");
        assertThat(VariableSources.parse(saved.getVariableSources()))
                .containsEntry("customer_page.name", "manual")
                .containsEntry("customer_page.phone", "plugin")
                .containsEntry("other", "import");
    }

    @Test
    @DisplayName("插件页面数据：命名空间或字段名非法、命名空间被标量占用时拒绝")
    void putPageDataRejectsInvalidInput() {
        when(environmentMapper.selectById("e1")).thenReturn(env("e1", "{\"customer_page\":\"占位\"}", null));

        assertThatThrownBy(() -> environmentService.putPageData("e1", "a.b", Map.of("x", "1")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> environmentService.putPageData("e1", "customer_page", Map.of("a.b", "1")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> environmentService.putPageData("e1", "customer_page", Map.of("x", "1")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("customer_page");
    }

    @Test
    @DisplayName("更新变量后来源对齐：删掉的路径不再记录，新出现的路径按手工")
    void updateAlignsSources() {
        when(environmentMapper.selectById("e1"))
                .thenReturn(env("e1", "{\"a\":\"1\",\"b\":\"2\"}", "{\"a\":\"import\",\"b\":\"plugin\"}"));
        Environment patch = new Environment();
        patch.setId("e1");
        patch.setVariables("{\"a\":\"1\",\"c\":\"3\"}");

        environmentService.updateEnvironment(patch);

        assertThat(VariableSources.parse(captured().getVariableSources()))
                .containsEntry("a", "import")
                .containsEntry("c", "manual")
                .doesNotContainKey("b");
    }
}
