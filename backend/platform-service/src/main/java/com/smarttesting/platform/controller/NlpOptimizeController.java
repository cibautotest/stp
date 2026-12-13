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
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import javax.annotation.Resource;
import javax.validation.Valid;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * NLP 优化接口：创建页「AI 优化」(full)、「创建」(rewrite)、详情页「AI 优化」(full) 三个入口共用。
 * 优化失败不降级：AI 不可用 / 输出不可解析 → 503，调用方不得把未优化内容当成功提交。
 */
@Slf4j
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
                    request.getNlp(), request.getProjectId(), request.getEnvironmentId(), request.getMode(),
                    request.getCaseVariables());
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

    @Operation(summary = "Optimize natural-language test steps (SSE)",
            description = "Streams the process: started → stage(exact) → stage(rewrite) → reasoning* → steps → stage(parameterize) → parameterize → complete. "
                    + "Parameterization is never auto-applied on this path: the values stay as written, candidates come back in the complete event.")
    @PostMapping(value = "/optimize/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public ResponseEntity<SseEmitter> optimizeStream(Authentication authentication, @Valid @RequestBody NlpOptimizeRequest request) {
        SseEmitter emitter = new SseEmitter(0L);
        HttpHeaders headers = new HttpHeaders();
        headers.setCacheControl("no-cache, no-transform");
        headers.set("X-Accel-Buffering", "no");
        headers.set("Connection", "keep-alive");

        ScheduledExecutorService heartbeatExecutor = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread thread = new Thread(r, "nlp-optimize-heartbeat");
            thread.setDaemon(true);
            return thread;
        });
        ScheduledFuture<?> heartbeat = heartbeatExecutor.scheduleAtFixedRate(() -> {
            try {
                emitter.send(SseEmitter.event().name("ping").data("keepalive"));
            } catch (Exception e) {
                log.debug("[NlpOptimizeStream] client disconnected", e);
            }
        }, 10, 10, TimeUnit.SECONDS);
        Runnable finish = () -> {
            heartbeat.cancel(true);
            heartbeatExecutor.shutdownNow();
        };
        emitter.onCompletion(finish);
        emitter.onTimeout(finish);
        emitter.onError(t -> finish.run());

        long startedAt = System.currentTimeMillis();
        new Thread(() -> {
            try {
                emitter.send(SseEmitter.event().name("started").data("AI optimization started"));
                NlpOptimizeService.StreamResult streamResult = nlpOptimizeService.optimizeStreaming(
                        request.getNlp(), request.getProjectId(), request.getEnvironmentId(), request.getMode(),
                        request.getCaseVariables(),
                        (name, data) -> {
                            try {
                                emitter.send(SseEmitter.event().name(name).data(data));
                            } catch (Exception e) {
                                throw new RuntimeException(e);
                            }
                        });
                NlpOptimizeResult result = streamResult.getResult();
                // 登记优化记录：前端在用户应用 / 放弃后回填采纳情况（与同步接口同一套统计）
                result.setOptimizeId(nlpOptimizeStatsService.recordShown(result, request.getSource(),
                        userIdOf(authentication), request.getProjectId(),
                        System.currentTimeMillis() - startedAt));
                Map<String, Object> complete = new LinkedHashMap<>();
                complete.put("result", result);
                complete.put("proposal", streamResult.getProposal());
                complete.put("optimizeId", result.getOptimizeId());
                emitter.send(SseEmitter.event().name("complete").data(complete));
                emitter.complete();
            } catch (IllegalArgumentException e) {
                sendError(emitter, e.getMessage() == null ? "参数不合法" : e.getMessage());
            } catch (IllegalStateException e) {
                sendError(emitter, e.getMessage() == null ? "AI 优化失败" : e.getMessage());
            } catch (Exception e) {
                log.error("[NlpOptimizeStream] failed", e);
                sendError(emitter, e.getMessage() == null ? "AI 优化失败" : e.getMessage());
            } finally {
                finish.run();
            }
        }, "nlp-optimize-stream").start();
        return ResponseEntity.ok().headers(headers).contentType(MediaType.TEXT_EVENT_STREAM).body(emitter);
    }

    /** 错误事件：前端据 event:error 展示原因并保留「重试」，不把未优化内容当成功 */
    private static void sendError(SseEmitter emitter, String message) {
        try {
            emitter.send(SseEmitter.event().name("error").data(message));
        } catch (Exception ignored) {
        }
        emitter.complete();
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
