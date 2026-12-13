package com.smarttesting.platform.controller;

import com.smarttesting.platform.entity.NlpOptimizeRecord;
import com.smarttesting.platform.model.NlpOptimizeAdoptionRequest;
import com.smarttesting.platform.model.NlpOptimizeRequest;
import com.smarttesting.platform.model.NlpOptimizeResult;
import com.smarttesting.platform.model.NlpOptimizeStats;
import com.smarttesting.platform.service.NlpOptimizeService;
import com.smarttesting.platform.service.NlpOptimizeStatsService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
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

    @Resource
    private NlpOptimizeStatsService nlpOptimizeStatsService;

    @Operation(summary = "Optimize natural-language test steps into structured steps")
    @PostMapping("/optimize")
    public ResponseEntity<?> optimize(Authentication authentication, @Valid @RequestBody NlpOptimizeRequest request) {
        long startedAt = System.currentTimeMillis();
        try {
            NlpOptimizeResult result = nlpOptimizeService.optimize(
                    request.getNlp(), request.getProjectId(), request.getEnvironmentId(), request.getMode());
            // 登记一条优化记录（optimizeId），前端在用户应用 / 放弃后回填采纳情况
            result.setOptimizeId(nlpOptimizeStatsService.recordShown(result, request.getSource(),
                    userIdOf(authentication), request.getProjectId(),
                    System.currentTimeMillis() - startedAt));
            return ResponseEntity.ok(result);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(error(e));
        } catch (IllegalStateException e) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(error(e));
        }
    }

    @Operation(summary = "Report whether an optimization result was applied or discarded")
    @PostMapping("/{optimizeId}/adoption")
    public ResponseEntity<?> reportAdoption(@PathVariable String optimizeId, Authentication authentication,
                                            @Valid @RequestBody NlpOptimizeAdoptionRequest request) {
        try {
            if ("apply".equals(request.getAction()) && (request.getFinalNlp() == null || request.getFinalNlp().isBlank())) {
                return ResponseEntity.badRequest().body(Map.of("error", "finalNlp is required when action is apply"));
            }
            NlpOptimizeRecord record = nlpOptimizeStatsService.reportAdoption(
                    optimizeId, request.getAction(), request.getCaseId(), request.getFinalNlp(), userIdOf(authentication));
            return ResponseEntity.ok(Map.of("status", record.getStatus(),
                    "aiStepCount", record.getAiStepCount() == null ? 0 : record.getAiStepCount(),
                    "adoptedStepCount", record.getAdoptedStepCount() == null ? 0 : record.getAdoptedStepCount()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(error(e));
        }
    }

    @Operation(summary = "AI optimization adoption statistics")
    @GetMapping("/stats")
    public ResponseEntity<NlpOptimizeStats> stats(@RequestParam(defaultValue = "30") int days) {
        return ResponseEntity.ok(nlpOptimizeStatsService.stats(days));
    }

    private static String userIdOf(Authentication authentication) {
        Object principal = authentication == null ? null : authentication.getPrincipal();
        return principal == null ? null : String.valueOf(principal);
    }

    private static Map<String, String> error(Exception e) {
        return Map.of("error", e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
    }
}
