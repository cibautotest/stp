package com.smarttesting.platform.controller;

import com.smarttesting.platform.entity.AiConfig;
import com.smarttesting.platform.service.AiConfigService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.ResponseEntity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * AI 配置接口单测：GET 明文返回 API Key（便于复制）；PUT 回传空白或旧版脱敏占位时保留原 key，不得把 "****xxxx" 写库。
 */
@ExtendWith(MockitoExtension.class)
class AiConfigControllerTest {

    @Mock
    private AiConfigService aiConfigService;

    @InjectMocks
    private AiConfigController controller;

    private static AiConfig current() {
        AiConfig c = new AiConfig();
        c.setId(1L);
        c.setBaseUrl("https://api.deepseek.com");
        c.setApiKey("sk-abcdef1234");
        c.setModelName("deepseek-v4-pro");
        return c;
    }

    private static AiConfig request(String apiKey) {
        AiConfig c = new AiConfig();
        c.setBaseUrl("https://api.deepseek.com");
        c.setApiKey(apiKey);
        c.setModelName("deepseek-flash");
        return c;
    }

    private AiConfig captured() {
        ArgumentCaptor<AiConfig> captor = ArgumentCaptor.forClass(AiConfig.class);
        verify(aiConfigService).updateById(captor.capture());
        return captor.getValue();
    }

    @Test
    @DisplayName("GET 明文返回 API Key（便于复制）")
    void getConfigReturnsPlainKey() {
        when(aiConfigService.getCurrentConfig()).thenReturn(current());
        ResponseEntity<?> resp = controller.getConfig();
        assertThat(resp.getBody()).isInstanceOf(AiConfig.class);
        assertThat(((AiConfig) resp.getBody()).getApiKey()).isEqualTo("sk-abcdef1234");
        assertThat(((AiConfig) resp.getBody()).getModelName()).isEqualTo("deepseek-v4-pro");
    }

    @Test
    @DisplayName("PUT 回传脱敏占位（页面未改 key）：保留库里真实 key，只更新其他字段")
    void maskedKeyKeepsCurrent() {
        when(aiConfigService.getCurrentConfig()).thenReturn(current());
        controller.updateConfig(request("****1234"));
        AiConfig saved = captured();
        assertThat(saved.getApiKey()).isEqualTo("sk-abcdef1234");
        assertThat(saved.getModelName()).isEqualTo("deepseek-flash");
        assertThat(saved.getId()).isEqualTo(1L);
    }

    @Test
    @DisplayName("PUT 回传空白 key：保留库里真实 key")
    void blankKeyKeepsCurrent() {
        when(aiConfigService.getCurrentConfig()).thenReturn(current());
        controller.updateConfig(request("  "));
        assertThat(captured().getApiKey()).isEqualTo("sk-abcdef1234");
    }

    @Test
    @DisplayName("PUT 回传 null key：保留库里真实 key")
    void nullKeyKeepsCurrent() {
        when(aiConfigService.getCurrentConfig()).thenReturn(current());
        controller.updateConfig(request(null));
        assertThat(captured().getApiKey()).isEqualTo("sk-abcdef1234");
    }

    @Test
    @DisplayName("PUT 回传新 key：以新值为准（两端空白去除）")
    void newKeyReplacesCurrent() {
        when(aiConfigService.getCurrentConfig()).thenReturn(current());
        controller.updateConfig(request("  sk-newkey9876  "));
        assertThat(captured().getApiKey()).isEqualTo("sk-newkey9876");
    }

    @Test
    @DisplayName("库中无配置：直接新建")
    void createsWhenAbsent() {
        when(aiConfigService.getCurrentConfig()).thenReturn(null);
        controller.updateConfig(request("sk-first"));
        ArgumentCaptor<AiConfig> captor = ArgumentCaptor.forClass(AiConfig.class);
        verify(aiConfigService).save(captor.capture());
        assertThat(captor.getValue().getApiKey()).isEqualTo("sk-first");
    }

    // ── 执行模型 ──

    private static AiConfig currentWithExecModel() {
        AiConfig c = current();
        c.setExecBaseUrl("https://exec.example.com/v1");
        c.setExecApiKey("sk-exec-5678");
        c.setExecModelName("qwen3-vl-plus");
        c.setExecModelFamily("qwen3-vl");
        return c;
    }

    private static AiConfig requestWithExec(String execModelName, String execApiKey) {
        AiConfig c = request(null);
        c.setExecModelName(execModelName);
        c.setExecApiKey(execApiKey);
        c.setExecBaseUrl("https://exec.example.com/v1");
        c.setExecModelFamily("qwen3-vl");
        return c;
    }

    @Test
    @DisplayName("GET：执行模型密钥明文返回，其余三项原样返回")
    void getConfigReturnsPlainExecApiKey() {
        when(aiConfigService.getCurrentConfig()).thenReturn(currentWithExecModel());
        AiConfig body = (AiConfig) controller.getConfig().getBody();
        assertThat(body.getExecApiKey()).isEqualTo("sk-exec-5678");
        assertThat(body.getExecBaseUrl()).isEqualTo("https://exec.example.com/v1");
        assertThat(body.getExecModelName()).isEqualTo("qwen3-vl-plus");
        assertThat(body.getExecModelFamily()).isEqualTo("qwen3-vl");
    }

    @Test
    @DisplayName("保存：只改执行模型名称、密钥缺省 → 沿用库中的执行模型密钥")
    void execKeyKeptWhenOmitted() {
        when(aiConfigService.getCurrentConfig()).thenReturn(currentWithExecModel());
        ResponseEntity<?> resp = controller.updateConfig(requestWithExec("qwen3-vl-max", null));
        assertThat(resp.getStatusCode().is2xxSuccessful()).isTrue();
        AiConfig saved = captured();
        assertThat(saved.getExecModelName()).isEqualTo("qwen3-vl-max");
        assertThat(saved.getExecApiKey()).isEqualTo("sk-exec-5678");
    }

    @Test
    @DisplayName("保存：执行模型名称传空串 → 整组四个字段清空")
    void execModelClearedByEmptyName() {
        when(aiConfigService.getCurrentConfig()).thenReturn(currentWithExecModel());
        ResponseEntity<?> resp = controller.updateConfig(requestWithExec("", "sk-ignored"));
        assertThat(resp.getStatusCode().is2xxSuccessful()).isTrue();
        AiConfig saved = captured();
        assertThat(saved.getExecModelName()).isEmpty();
        assertThat(saved.getExecApiKey()).isEmpty();
        assertThat(saved.getExecBaseUrl()).isEmpty();
        assertThat(saved.getExecModelFamily()).isEmpty();
    }

    @Test
    @DisplayName("保存：填了执行模型名称但新旧密钥都没有 → 400，不写库")
    void execModelWithoutKeyRejected() {
        when(aiConfigService.getCurrentConfig()).thenReturn(current());
        ResponseEntity<?> resp = controller.updateConfig(requestWithExec("qwen3-vl-plus", null));
        assertThat(resp.getStatusCodeValue()).isEqualTo(400);
        assertThat(resp.getBody()).isEqualTo(java.util.Map.of("error", "缺少执行模型密钥"));
        verify(aiConfigService, org.mockito.Mockito.never()).updateById(org.mockito.ArgumentMatchers.any());
    }

    @Test
    @DisplayName("保存：请求不带执行模型字段 → 不修改已有的执行模型")
    void execModelUntouchedWhenAbsent() {
        when(aiConfigService.getCurrentConfig()).thenReturn(currentWithExecModel());
        controller.updateConfig(request("sk-abcdef1234"));
        AiConfig saved = captured();
        assertThat(saved.getExecModelName()).isNull();
        assertThat(saved.getExecApiKey()).isNull();
        assertThat(saved.getVisionModelName()).isNull();
    }

    // ── 视觉识别模型 ──

    private static AiConfig currentWithVisionModel() {
        AiConfig c = currentWithExecModel();
        c.setVisionBaseUrl("https://vision.example.com/v1");
        c.setVisionApiKey("sk-vision-9876");
        c.setVisionModelName("qwen-vl-max");
        c.setVisionModelFamily("qwen-vl");
        return c;
    }

    private static AiConfig requestWithVision(String visionModelName, String visionBaseUrl, String visionApiKey) {
        AiConfig c = request(null);
        c.setVisionModelName(visionModelName);
        c.setVisionBaseUrl(visionBaseUrl);
        c.setVisionApiKey(visionApiKey);
        c.setVisionModelFamily("qwen-vl");
        return c;
    }

    @Test
    @DisplayName("GET：视觉识别模型密钥明文返回，其余三项原样返回")
    void getConfigReturnsPlainVisionApiKey() {
        when(aiConfigService.getCurrentConfig()).thenReturn(currentWithVisionModel());
        AiConfig body = (AiConfig) controller.getConfig().getBody();
        assertThat(body.getVisionApiKey()).isEqualTo("sk-vision-9876");
        assertThat(body.getVisionBaseUrl()).isEqualTo("https://vision.example.com/v1");
        assertThat(body.getVisionModelName()).isEqualTo("qwen-vl-max");
        assertThat(body.getVisionModelFamily()).isEqualTo("qwen-vl");
    }

    @Test
    @DisplayName("保存：新增视觉识别模型且密钥留空 → 沿用库中的视觉模型密钥")
    void visionKeyKeptWhenOmitted() {
        when(aiConfigService.getCurrentConfig()).thenReturn(currentWithVisionModel());
        ResponseEntity<?> resp = controller.updateConfig(
                requestWithVision("qwen-vl-plus", "https://vision.example.com/v1", null));
        assertThat(resp.getStatusCode().is2xxSuccessful()).isTrue();
        AiConfig saved = captured();
        assertThat(saved.getVisionModelName()).isEqualTo("qwen-vl-plus");
        assertThat(saved.getVisionApiKey()).isEqualTo("sk-vision-9876");
        assertThat(saved.getVisionBaseUrl()).isEqualTo("https://vision.example.com/v1");
    }

    @Test
    @DisplayName("保存：视觉识别模型名称传空串 → 整组四个字段清空")
    void visionModelClearedByEmptyName() {
        when(aiConfigService.getCurrentConfig()).thenReturn(currentWithVisionModel());
        ResponseEntity<?> resp = controller.updateConfig(requestWithVision("", "https://ignored", "sk-ignored"));
        assertThat(resp.getStatusCode().is2xxSuccessful()).isTrue();
        AiConfig saved = captured();
        assertThat(saved.getVisionModelName()).isEmpty();
        assertThat(saved.getVisionApiKey()).isEmpty();
        assertThat(saved.getVisionBaseUrl()).isEmpty();
        assertThat(saved.getVisionModelFamily()).isEmpty();
    }

    @Test
    @DisplayName("保存：未配置执行规划模型时也可单独配置视觉识别模型")
    void visionModelAllowedWithoutPlanningModel() {
        when(aiConfigService.getCurrentConfig()).thenReturn(current());
        ResponseEntity<?> resp = controller.updateConfig(
                requestWithVision("qwen-vl-max", "https://vision.example.com/v1", "sk-vision"));
        assertThat(resp.getStatusCode().is2xxSuccessful()).isTrue();
        AiConfig saved = captured();
        assertThat(saved.getVisionModelName()).isEqualTo("qwen-vl-max");
        assertThat(saved.getVisionApiKey()).isEqualTo("sk-vision");
        assertThat(saved.getVisionBaseUrl()).isEqualTo("https://vision.example.com/v1");
        assertThat(saved.getExecModelName()).isNull();
    }

    @Test
    @DisplayName("保存：配置视觉识别模型但缺密钥（无旧值）→ 400，不写库")
    void visionModelRequiresKey() {
        when(aiConfigService.getCurrentConfig()).thenReturn(current());
        ResponseEntity<?> resp = controller.updateConfig(
                requestWithVision("qwen-vl-max", "https://vision.example.com/v1", null));
        assertThat(resp.getStatusCodeValue()).isEqualTo(400);
        assertThat(resp.getBody()).isEqualTo(java.util.Map.of("error", "缺少视觉识别模型密钥"));
        verify(aiConfigService, org.mockito.Mockito.never()).updateById(org.mockito.ArgumentMatchers.any());
    }

    @Test
    @DisplayName("保存：视觉识别模型缺 Base URL → 400，不写库")
    void visionModelRequiresBaseUrl() {
        when(aiConfigService.getCurrentConfig()).thenReturn(currentWithExecModel());
        ResponseEntity<?> resp = controller.updateConfig(requestWithVision("qwen-vl-max", "  ", "sk-vision"));
        assertThat(resp.getStatusCodeValue()).isEqualTo(400);
        assertThat(resp.getBody()).isEqualTo(java.util.Map.of("error", "缺少视觉识别模型 Base URL"));
        verify(aiConfigService, org.mockito.Mockito.never()).updateById(org.mockito.ArgumentMatchers.any());
    }

    @Test
    @DisplayName("保存：清空执行规划模型且未传视觉识别模型 → 视觉识别模型保持不变")
    void clearingPlanningKeepsVisionUntouched() {
        when(aiConfigService.getCurrentConfig()).thenReturn(currentWithVisionModel());
        ResponseEntity<?> resp = controller.updateConfig(requestWithExec("", null));
        assertThat(resp.getStatusCode().is2xxSuccessful()).isTrue();
        AiConfig saved = captured();
        assertThat(saved.getExecModelName()).isEmpty();
        // 视觉字段为 null 表示不更新（按主键更新时跳过），库中已有视觉模型配置保留
        assertThat(saved.getVisionModelName()).isNull();
        assertThat(saved.getVisionApiKey()).isNull();
        assertThat(saved.getVisionBaseUrl()).isNull();
        assertThat(saved.getVisionModelFamily()).isNull();
    }

    @Test
    @DisplayName("保存：清空执行规划模型的同时更新视觉识别模型 → 允许保存")
    void clearingPlanningWithVisionAllowed() {
        when(aiConfigService.getCurrentConfig()).thenReturn(currentWithVisionModel());
        AiConfig request = requestWithVision("qwen-vl-max-2", "https://vision2.example.com/v1", "sk-vision2");
        request.setExecModelName("");
        ResponseEntity<?> resp = controller.updateConfig(request);
        assertThat(resp.getStatusCode().is2xxSuccessful()).isTrue();
        AiConfig saved = captured();
        assertThat(saved.getExecModelName()).isEmpty();
        assertThat(saved.getVisionModelName()).isEqualTo("qwen-vl-max-2");
        assertThat(saved.getVisionApiKey()).isEqualTo("sk-vision2");
        assertThat(saved.getVisionBaseUrl()).isEqualTo("https://vision2.example.com/v1");
    }
}
