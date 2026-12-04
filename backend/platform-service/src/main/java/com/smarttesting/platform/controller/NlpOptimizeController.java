package com.smarttesting.platform.controller;

import com.smarttesting.platform.model.NlpOptimizeRequest;
import com.smarttesting.platform.model.NlpOptimizeResult;
import com.smarttesting.platform.service.NlpOptimizeService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.annotation.Resource;
import javax.validation.Valid;
import java.util.Map;

/**
 * NLP 优化接口：创建页「AI 优化」(full)、「创建」(rewrite)、详情页「AI 优化」(full) 三个入口共用。
 * 优化失败不降级：AI 不可用 / 输出不可解析 → 503，调用方不得把未优化内容当成功提交。
 */
@Tag(name = "NlpOptimize", description = "Natural-language step optimization")
@RestController
@RequestMapping("/api/platform/nlp")
public class NlpOptimizeController {

    @Resource
    private NlpOptimizeService nlpOptimizeService;

    @Operation(summary = "Optimize natural-language test steps into structured steps")
    @PostMapping("/optimize")
    public ResponseEntity<?> optimize(@Valid @RequestBody NlpOptimizeRequest request) {
        try {
            NlpOptimizeResult result = nlpOptimizeService.optimize(
                    request.getNlp(), request.getProjectId(), request.getEnvironmentId(), request.getMode());
            return ResponseEntity.ok(result);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(error(e));
        } catch (IllegalStateException e) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(error(e));
        }
    }

    private static Map<String, String> error(Exception e) {
        return Map.of("error", e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
    }
}
