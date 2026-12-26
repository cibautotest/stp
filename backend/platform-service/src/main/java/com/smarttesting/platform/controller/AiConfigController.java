package com.smarttesting.platform.controller;

import com.smarttesting.platform.entity.AiConfig;
import com.smarttesting.platform.service.AiConfigService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.annotation.Resource;
import javax.validation.Valid;
import java.util.Map;

@Tag(name = "AI Config", description = "AI model configuration APIs")
@RestController
@RequestMapping("/api/platform")
public class AiConfigController {

    @Resource
    private AiConfigService aiConfigService;

    @Operation(summary = "Get AI config")
    @GetMapping("/config")
    public ResponseEntity<?> getConfig() {
        AiConfig config = aiConfigService.getCurrentConfig();
        if (config == null) {
            return ResponseEntity.ok(Map.of());
        }
        AiConfig view = new AiConfig();
        view.setId(config.getId());
        view.setBaseUrl(config.getBaseUrl());
        view.setModelName(config.getModelName());
        view.setModelFamily(config.getModelFamily());
        view.setBrowserHeadless(config.getBrowserHeadless());
        view.setCodeScreenshotMode(config.getCodeScreenshotMode());
        // API Key 明文返回，配置页需要直接复制；保存时仍用 resolveApiKey 防止空白/旧脱敏占位覆盖真实密钥
        view.setApiKey(config.getApiKey());
        view.setExecBaseUrl(config.getExecBaseUrl());
        view.setExecApiKey(config.getExecApiKey());
        view.setExecModelName(config.getExecModelName());
        view.setExecModelFamily(config.getExecModelFamily());
        view.setVisionBaseUrl(config.getVisionBaseUrl());
        view.setVisionApiKey(config.getVisionApiKey());
        view.setVisionModelName(config.getVisionModelName());
        view.setVisionModelFamily(config.getVisionModelFamily());
        return ResponseEntity.ok(view);
    }

    /** 脱敏：仅保留末 4 位；过短的 key 原样返回（仅用于兼容旧前端回传的脱敏占位） */
    static String maskApiKey(String apiKey) {
        return apiKey != null && apiKey.length() > 4 ? "****" + apiKey.substring(apiKey.length() - 4) : apiKey;
    }

    /**
     * 决定本次保存应落库的 apiKey：
     * 空白值保留库里真实 key；兼容旧版前端把脱敏占位（****xxxx）原样回传时不冲掉密钥。
     */
    static String resolveApiKey(String incoming, String current) {
        String key = incoming == null ? "" : incoming.trim();
        if (key.isEmpty() || key.equals(maskApiKey(current))) {
            return current;
        }
        return key;
    }

    /**
     * 按本次保存的请求决定执行模型四个字段的落库值，并把它们写到 config 上。
     * execModelName 为 null → 本次不修改执行模型（四个字段置 null，按主键更新时会被跳过）；
     * execModelName 为空串 → 清除整组执行模型；
     * execModelName 非空 → 更新，execApiKey 缺省时沿用旧值；新旧密钥都没有时返回错误信息（此时返回 null 表示没有错误）。
     */
    static String resolveExecModel(AiConfig config, AiConfig current) {
        String name = config.getExecModelName();
        if (name == null) {
            config.setExecBaseUrl(null);
            config.setExecApiKey(null);
            config.setExecModelFamily(null);
            return null;
        }
        name = name.trim();
        if (name.isEmpty()) {
            config.setExecBaseUrl("");
            config.setExecApiKey("");
            config.setExecModelName("");
            config.setExecModelFamily("");
            return null;
        }
        String currentKey = current != null ? current.getExecApiKey() : null;
        String key = resolveApiKey(config.getExecApiKey(), currentKey);
        if (key == null || key.isBlank()) {
            return "缺少执行模型密钥";
        }
        config.setExecModelName(name);
        config.setExecApiKey(key);
        config.setExecBaseUrl(trimToNull(config.getExecBaseUrl()));
        config.setExecModelFamily(trimToNull(config.getExecModelFamily()));
        return null;
    }

    /**
     * 按本次保存的请求决定视觉识别模型四个字段的落库值，并把它们写到 config 上。
     * visionModelName 为 null → 本次不修改视觉识别模型（四个字段置 null，按主键更新时会被跳过）；
     * visionModelName 为空串 → 清除整组视觉识别模型；
     * visionModelName 非空 → 独立配置（不依赖执行规划模型），Base URL 与密钥必填（密钥缺省沿用旧值）。
     */
    static String resolveVisionModel(AiConfig config, AiConfig current) {
        String name = config.getVisionModelName();
        if (name == null) {
            config.setVisionBaseUrl(null);
            config.setVisionApiKey(null);
            config.setVisionModelFamily(null);
            return null;
        }
        name = name.trim();
        if (name.isEmpty()) {
            config.setVisionBaseUrl("");
            config.setVisionApiKey("");
            config.setVisionModelName("");
            config.setVisionModelFamily("");
            return null;
        }
        String currentKey = current != null ? current.getVisionApiKey() : null;
        String key = resolveApiKey(config.getVisionApiKey(), currentKey);
        if (key == null || key.isBlank()) {
            return "缺少视觉识别模型密钥";
        }
        String baseUrl = trimToNull(config.getVisionBaseUrl());
        if (baseUrl == null) {
            return "缺少视觉识别模型 Base URL";
        }
        config.setVisionModelName(name);
        config.setVisionApiKey(key);
        config.setVisionBaseUrl(baseUrl);
        config.setVisionModelFamily(trimToNull(config.getVisionModelFamily()));
        return null;
    }

    private static String trimToNull(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    @Operation(summary = "Save AI config")
    @PostMapping("/config")
    public ResponseEntity<?> saveConfig(@Parameter(description = "AI config payload") @Valid @RequestBody AiConfig config) {
        return updateConfig(config);
    }

    @Operation(summary = "Update AI config")
    @PutMapping("/config")
    public ResponseEntity<?> updateConfig(@Parameter(description = "AI config payload") @Valid @RequestBody AiConfig config) {
        AiConfig current = aiConfigService.getCurrentConfig();
        String execModelError = resolveExecModel(config, current);
        if (execModelError != null) {
            return ResponseEntity.badRequest().body(Map.of("error", execModelError));
        }
        String visionModelError = resolveVisionModel(config, current);
        if (visionModelError != null) {
            return ResponseEntity.badRequest().body(Map.of("error", visionModelError));
        }
        if (current != null) {
            config.setId(current.getId());
            config.setApiKey(resolveApiKey(config.getApiKey(), current.getApiKey()));
            aiConfigService.updateById(config);
        } else {
            aiConfigService.save(config);
        }
        return ResponseEntity.ok(Map.of("success", true));
    }
}
