package com.smarttesting.platform.controller;

import com.smarttesting.platform.entity.TestCase;
import com.smarttesting.platform.service.CaseExecutionService;
import com.smarttesting.platform.service.EnvironmentService;
import com.smarttesting.platform.service.NlpStandardizationService;
import com.smarttesting.platform.service.TestCaseService;
import com.smarttesting.platform.service.YamlGeneratorService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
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
 * 用例接口的步骤上下文校验与更新语义：
 * 入参非法 400；显式传入整体替换（{} 清空）；只改 nlp 时按行匹配迁移；只改上下文不置录制脚本 STALE。
 */
@ExtendWith(MockitoExtension.class)
class TestCaseControllerStepContextsTest {

    @Mock private TestCaseService testCaseService;
    @Mock private YamlGeneratorService yamlGeneratorService;
    @Mock private NlpStandardizationService nlpStandardizationService;
    @Mock private EnvironmentService environmentService;
    @Mock private CaseExecutionService caseExecutionService;

    @InjectMocks private TestCaseController controller;

    private static TestCase existingCase() {
        TestCase tc = new TestCase();
        tc.setId("c1");
        tc.setProjectId("p1");
        tc.setName("用例");
        tc.setNlp("打开页面\n点击选择下拉框\n点击查询");
        tc.setStepContexts("{\"1\":\"很长的下拉框，向下滚动再匹配\"}");
        tc.setScript("await stp.click(page, [], '点击查询');");
        tc.setScriptStatus("RECORDED");
        return tc;
    }

    @Test
    @DisplayName("更新：显式传 stepContexts 校验后整体替换（trim/去空）")
    void updateReplacesStepContexts() {
        TestCase existing = existingCase();
        when(testCaseService.getById("c1")).thenReturn(existing);

        TestCase patch = new TestCase();
        patch.setStepContexts("{\"0\":\"  上下文0  \",\"1\":\"\"}");

        ResponseEntity<?> resp = controller.update("c1", patch, null);

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(existing.getStepContexts()).isEqualTo("{\"0\":\"上下文0\"}");
    }

    @Test
    @DisplayName("更新：显式传 {} 清空步骤上下文")
    void updateClearsStepContexts() {
        TestCase existing = existingCase();
        when(testCaseService.getById("c1")).thenReturn(existing);

        TestCase patch = new TestCase();
        patch.setStepContexts("{}");

        ResponseEntity<?> resp = controller.update("c1", patch, null);

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(existing.getStepContexts()).isEqualTo("{}");
    }

    @Test
    @DisplayName("更新：只改 nlp 不传 stepContexts → 按行匹配迁移（插入行后索引后移）")
    void updateMigratesContextsWhenNlpChanged() {
        TestCase existing = existingCase();
        when(testCaseService.getById("c1")).thenReturn(existing);

        TestCase patch = new TestCase();
        patch.setNlp("前置打开页面\n打开页面\n点击选择下拉框\n点击查询");

        ResponseEntity<?> resp = controller.update("c1", patch, null);

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(existing.getStepContexts()).isEqualTo("{\"2\":\"很长的下拉框，向下滚动再匹配\"}");
        // nlp 变更仍按既有语义置录制脚本 STALE
        assertThat(existing.getScriptStatus()).isEqualTo("STALE");
    }

    @Test
    @DisplayName("更新：只改 stepContexts 不改 nlp → 不置录制脚本 STALE")
    void updateContextsDoesNotMarkScriptStale() {
        TestCase existing = existingCase();
        when(testCaseService.getById("c1")).thenReturn(existing);

        TestCase patch = new TestCase();
        patch.setStepContexts("{\"0\":\"新的上下文\"}");

        ResponseEntity<?> resp = controller.update("c1", patch, null);

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(existing.getScriptStatus()).isEqualTo("RECORDED");
    }

    @Test
    @DisplayName("更新：stepContexts 越界 / 超长返回 400 且不落库")
    void updateRejectsInvalidContexts() {
        TestCase existing = existingCase();
        when(testCaseService.getById("c1")).thenReturn(existing);

        TestCase outOfRange = new TestCase();
        outOfRange.setStepContexts("{\"9\":\"越界\"}");
        assertThat(controller.update("c1", outOfRange, null).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(existing.getStepContexts()).isEqualTo("{\"1\":\"很长的下拉框，向下滚动再匹配\"}");

        TestCase tooLong = new TestCase();
        tooLong.setStepContexts("{\"0\":\"" + "a".repeat(2001) + "\"}");
        assertThat(controller.update("c1", tooLong, null).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        verify(testCaseService, never()).updateById(any(TestCase.class));
    }

    @Test
    @DisplayName("创建：带上下文且已优化时跳过标准化，落库规范 JSON")
    void createStoresNormalizedContexts() {
        when(environmentService.normalizeCaseEnvironment(anyString(), any())).thenReturn(null);

        TestCase payload = new TestCase();
        payload.setProjectId("p1");
        payload.setDirectoryId("d1");
        payload.setName("新建用例");
        payload.setNlp("打开页面\n点击选择下拉框");
        payload.setStepContexts("{\"1\":\" 很长的下拉框 \"}");
        payload.setNlpOptimized(Boolean.TRUE);

        ResponseEntity<?> resp = controller.create(payload, null);

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        verify(testCaseService).save(payload);
        assertThat(payload.getStepContexts()).isEqualTo("{\"1\":\"很长的下拉框\"}");
        verify(nlpStandardizationService, never()).standardize(anyString());
    }

    @Test
    @DisplayName("创建：带上下文且未优化时走 standardizeWithContexts 并保存重排后的上下文")
    void createStandardizesWithContexts() {
        when(environmentService.normalizeCaseEnvironment(anyString(), any())).thenReturn(null);
        when(nlpStandardizationService.standardizeWithContexts("打开页面\n点击下拉框", "{\"1\":\"上下文\"}"))
                .thenReturn(new NlpStandardizationService.StandardizeResult("打开页面\n点击下拉框\n拆分步骤", "{\"1\":\"上下文\"}"));

        TestCase payload = new TestCase();
        payload.setProjectId("p1");
        payload.setDirectoryId("d1");
        payload.setName("新建用例");
        payload.setNlp("打开页面\n点击下拉框");
        payload.setStepContexts("{\"1\":\"上下文\"}");

        ResponseEntity<?> resp = controller.create(payload, null);

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(payload.getNlp()).isEqualTo("打开页面\n点击下拉框\n拆分步骤");
        assertThat(payload.getStepContexts()).isEqualTo("{\"1\":\"上下文\"}");
    }

    @Test
    @DisplayName("创建：非法 stepContexts 返回 400 且不保存")
    void createRejectsInvalidContexts() {
        TestCase payload = new TestCase();
        payload.setProjectId("p1");
        payload.setName("新建用例");
        payload.setNlp("只有一步");
        payload.setStepContexts("{\"1\":\"越界\"}");

        ResponseEntity<?> resp = controller.create(payload, null);

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        verify(testCaseService, never()).save(any(TestCase.class));
    }
}
