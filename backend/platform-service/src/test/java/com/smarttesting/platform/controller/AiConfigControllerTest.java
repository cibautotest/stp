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
 * AI 配置接口单测：GET 返回脱敏 key；PUT 回传脱敏占位 / 空值时保留原 key，不得把 "****xxxx" 写库。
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
    @DisplayName("GET 返回脱敏 key（仅保留末 4 位）")
    void getConfigMasksKey() {
        when(aiConfigService.getCurrentConfig()).thenReturn(current());
        ResponseEntity<?> resp = controller.getConfig();
        assertThat(resp.getBody()).isInstanceOf(AiConfig.class);
        assertThat(((AiConfig) resp.getBody()).getApiKey()).isEqualTo("****1234");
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
}
