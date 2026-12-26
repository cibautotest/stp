package com.smarttesting.platform.service;

import com.smarttesting.platform.entity.AiConfig;
import com.smarttesting.platform.model.ExecuteRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 执行模型解析：已配置时得到四项齐全的执行模型负载；未配置（名称为空或整行不存在）时返回 null，不下发。
 */
@ExtendWith(MockitoExtension.class)
class AiConfigServiceTest {

    @InjectMocks
    private AiConfigService service;

    @Test
    @DisplayName("已配置执行模型：四项配置与配置行一致")
    void configuredExecutionModel() {
        AiConfig config = new AiConfig();
        config.setExecBaseUrl("https://exec.example.com/v1");
        config.setExecApiKey("sk-exec");
        config.setExecModelName("qwen3-vl-plus");
        config.setExecModelFamily("qwen3-vl");

        ExecuteRequest.ExecutionModel model = AiConfigService.toExecutionModel(config);

        assertThat(model).isNotNull();
        assertThat(model.getBaseUrl()).isEqualTo("https://exec.example.com/v1");
        assertThat(model.getApiKey()).isEqualTo("sk-exec");
        assertThat(model.getModelName()).isEqualTo("qwen3-vl-plus");
        assertThat(model.getModelFamily()).isEqualTo("qwen3-vl");
        assertThat(model.getVisionModelName()).isNull();
        assertThat(model.getVisionBaseUrl()).isNull();
    }

    @Test
    @DisplayName("仅配置视觉识别模型：执行规划模型未配置时，执行规划与视觉识别都使用视觉模型")
    void visionOnlyFallsBackToExecutionModel() {
        AiConfig config = new AiConfig();
        config.setVisionBaseUrl("https://vision.example.com/v1");
        config.setVisionApiKey("sk-vision");
        config.setVisionModelName("qwen-vl-max");
        config.setVisionModelFamily("qwen-vl");

        ExecuteRequest.ExecutionModel model = AiConfigService.toExecutionModel(config);

        assertThat(model).isNotNull();
        assertThat(model.getBaseUrl()).isEqualTo("https://vision.example.com/v1");
        assertThat(model.getApiKey()).isEqualTo("sk-vision");
        assertThat(model.getModelName()).isEqualTo("qwen-vl-max");
        assertThat(model.getModelFamily()).isEqualTo("qwen-vl");
        assertThat(model.getVisionBaseUrl()).isEqualTo("https://vision.example.com/v1");
        assertThat(model.getVisionModelName()).isEqualTo("qwen-vl-max");
    }

    @Test
    @DisplayName("执行规划模型与视觉识别模型同时配置：执行规划用执行模型，视觉识别用视觉模型")
    void visionModelKeepsExecutionModelSeparate() {
        AiConfig config = new AiConfig();
        config.setExecBaseUrl("https://exec.example.com/v1");
        config.setExecApiKey("sk-exec");
        config.setExecModelName("qwen3-vl-plus");
        config.setExecModelFamily("qwen3-vl");
        config.setVisionBaseUrl("https://vision.example.com/v1");
        config.setVisionApiKey("sk-vision");
        config.setVisionModelName("qwen-vl-max");
        config.setVisionModelFamily("qwen-vl");

        ExecuteRequest.ExecutionModel model = AiConfigService.toExecutionModel(config);

        assertThat(model).isNotNull();
        assertThat(model.getModelName()).isEqualTo("qwen3-vl-plus");
        assertThat(model.getVisionBaseUrl()).isEqualTo("https://vision.example.com/v1");
        assertThat(model.getVisionApiKey()).isEqualTo("sk-vision");
        assertThat(model.getVisionModelName()).isEqualTo("qwen-vl-max");
        assertThat(model.getVisionModelFamily()).isEqualTo("qwen-vl");
    }

    @Test
    @DisplayName("未配置执行模型：名称为空（null / 空串）或没有配置行 → null")
    void notConfiguredReturnsNull() {
        AiConfig blankName = new AiConfig();
        blankName.setExecModelName("  ");
        blankName.setExecApiKey("sk-orphan");

        assertThat(AiConfigService.toExecutionModel(blankName)).isNull();
        assertThat(AiConfigService.toExecutionModel(new AiConfig())).isNull();
        assertThat(AiConfigService.toExecutionModel(null)).isNull();
    }

    @Test
    @DisplayName("平台节点链路的执行模型：未单独配置执行模型时回退为生成模型配置；两者都没有 → null")
    void fallbackToGenerationModel() {
        AiConfig config = new AiConfig();
        config.setBaseUrl("https://gen.example.com/v1");
        config.setApiKey("sk-gen");
        config.setModelName("qwen-max");
        config.setModelFamily("qwen3-vl");

        ExecuteRequest.ExecutionModel model = AiConfigService.generationModel(config);

        assertThat(model.getModelName()).isEqualTo("qwen-max");
        assertThat(model.getApiKey()).isEqualTo("sk-gen");
        assertThat(AiConfigService.generationModel(new AiConfig())).isNull();
    }
}
