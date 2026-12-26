package com.smarttesting.platform.controller;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smarttesting.platform.entity.TestCase;
import com.smarttesting.platform.service.CaseExecutionService;
import com.smarttesting.platform.service.EnvironmentService;
import com.smarttesting.platform.service.NlpStandardizationService;
import com.smarttesting.platform.service.TestCaseService;
import com.smarttesting.platform.service.YamlGeneratorService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 创建用例时的 NLP 标准化分支：未经优化的 nlp 走标准化；
 * 带 nlpOptimized=true（已由统一 NLP 优化服务产出）的 nlp 原样落库，且标记不外泄到响应。
 */
@ExtendWith(MockitoExtension.class)
class TestCaseControllerCreateTest {

    private static final String OPTIMIZED_NLP = "在登录页面的用户名输入框中输入参数${账号}的值\n点击登录页面的登录按钮";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Mock
    private TestCaseService testCaseService;
    @Mock
    private YamlGeneratorService yamlGeneratorService;
    @Mock
    private NlpStandardizationService nlpStandardizationService;
    @Mock
    private EnvironmentService environmentService;
    @Mock
    private CaseExecutionService caseExecutionService;

    @InjectMocks
    private TestCaseController controller;

    private static TestCase payload(Boolean optimizedFlag) {
        TestCase tc = new TestCase();
        tc.setProjectId("p1");
        tc.setDirectoryId("d1");
        tc.setName("登录测试");
        tc.setNlp(OPTIMIZED_NLP);
        tc.setNlpOptimized(optimizedFlag);
        return tc;
    }

    @Test
    @DisplayName("未带优化标记：创建时照常执行 NLP 标准化")
    void standardizesWhenNotOptimized() {
        when(environmentService.normalizeCaseEnvironment(anyString(), any())).thenReturn(null);
        when(nlpStandardizationService.standardize(OPTIMIZED_NLP)).thenReturn("标准化后的步骤");
        when(testCaseService.save(any(TestCase.class))).thenReturn(true);

        ResponseEntity<?> resp = controller.create(payload(null), null);

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        ArgumentCaptor<TestCase> saved = ArgumentCaptor.forClass(TestCase.class);
        verify(testCaseService).save(saved.capture());
        assertThat(saved.getValue().getNlp()).isEqualTo("标准化后的步骤");
        assertThat(saved.getValue().getStatus()).isEqualTo("PENDING");
    }

    @Test
    @DisplayName("带优化标记：跳过二次标准化，优化后的步骤原样落库")
    void skipsStandardizationWhenOptimized() {
        when(environmentService.normalizeCaseEnvironment(anyString(), any())).thenReturn(null);
        when(testCaseService.save(any(TestCase.class))).thenReturn(true);

        ResponseEntity<?> resp = controller.create(payload(Boolean.TRUE), null);

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        verify(nlpStandardizationService, never()).standardize(anyString());
        ArgumentCaptor<TestCase> saved = ArgumentCaptor.forClass(TestCase.class);
        verify(testCaseService).save(saved.capture());
        assertThat(saved.getValue().getNlp()).isEqualTo(OPTIMIZED_NLP);
        // 标记为请求侧专用：序列化时不得出现在响应 JSON 中（包括 null）
        assertThat(saved.getValue().getNlpOptimized()).isNull();
        TestCase requestBody = new TestCase();
        try {
            requestBody.setNlpOptimized(Boolean.TRUE);
            assertThat(MAPPER.writeValueAsString(requestBody)).contains("\"nlpOptimized\":true");
            requestBody.setNlpOptimized(null);
            assertThat(MAPPER.writeValueAsString(requestBody)).doesNotContain("nlpOptimized");
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private TestCase existingCase() {
        TestCase existing = new TestCase();
        existing.setId("c1");
        existing.setProjectId("p1");
        existing.setEnvironmentId("e1");
        return existing;
    }

    @Test
    @DisplayName("更新用例：environmentId 传空串 = 清除执行环境（updateById 忽略 null，须显式置空落库）")
    void updateClearsEnvironmentWhenBlankSent() {
        when(testCaseService.getById("c1")).thenReturn(existingCase());
        when(environmentService.normalizeCaseEnvironment("p1", "")).thenReturn(null);

        TestCase patch = new TestCase();
        patch.setEnvironmentId("");
        ResponseEntity<?> resp = controller.update("c1", patch, null);

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
        verify(testCaseService).clearEnvironment("c1");
    }

    @Test
    @DisplayName("更新用例：不传 environmentId = 不动执行环境")
    void updateKeepsEnvironmentWhenNotSent() {
        when(testCaseService.getById("c1")).thenReturn(existingCase());

        TestCase patch = new TestCase();
        patch.setName("改名");
        ResponseEntity<?> resp = controller.update("c1", patch, null);

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
        verify(testCaseService, never()).clearEnvironment(anyString());
    }
}
