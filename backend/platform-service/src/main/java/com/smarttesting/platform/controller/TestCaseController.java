package com.smarttesting.platform.controller;

import com.smarttesting.platform.entity.CaseCache;
import com.smarttesting.platform.entity.TestCase;
import com.smarttesting.platform.model.ActionStep;
import com.smarttesting.platform.model.FinalScriptPreview;
import com.smarttesting.platform.model.IdsRequest;
import com.smarttesting.platform.model.NlpRequest;
import com.smarttesting.platform.service.CaseExecutionService;
import com.smarttesting.platform.service.EnvironmentService;
import com.smarttesting.platform.service.NlpStandardizationService;
import com.smarttesting.platform.service.TestCaseService;
import com.smarttesting.platform.service.YamlGeneratorService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import javax.annotation.Resource;
import javax.validation.Valid;
import javax.validation.constraints.Size;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

@Tag(name = "Test Cases", description = "Test case CRUD, generation and batch operation APIs")
@RestController
@RequestMapping("/api/platform/cases")
@Validated
public class TestCaseController {

    private static final Logger log = LoggerFactory.getLogger(TestCaseController.class);

    @Resource
    private TestCaseService testCaseService;

    @Resource
    private YamlGeneratorService yamlGeneratorService;

    @Resource
    private NlpStandardizationService nlpStandardizationService;

    @Resource
    private EnvironmentService environmentService;

    @Resource
    private CaseExecutionService caseExecutionService;

    @Operation(summary = "List test cases")
    @GetMapping
    public ResponseEntity<List<TestCase>> list(
            @Parameter(description = "Project ID filter", schema = @Schema(maxLength = 64)) @Size(max = 64) @RequestParam(required = false) String projectId,
            Authentication authentication) {
        Long userId = authentication != null ? (Long) authentication.getPrincipal() : null;
        String role = authentication != null ?
                authentication.getAuthorities().stream().findFirst()
                        .map(a -> a.getAuthority().replace("ROLE_", "").toLowerCase())
                        .orElse("general") : "general";

        if (projectId != null && !projectId.isBlank()) {
            List<TestCase> cases = testCaseService.listByProjectId(projectId, userId, role);
            testCaseService.fillLastReportStatus(cases);
            testCaseService.fillUserNames(cases);
            return ResponseEntity.ok(cases);
        }
        List<TestCase> cases = testCaseService.listWithAuth(userId, role);
        testCaseService.fillLastReportStatus(cases);
        testCaseService.fillUserNames(cases);
        return ResponseEntity.ok(cases);
    }

    @Operation(summary = "Get test case detail")
    @GetMapping("/{id}")
    public ResponseEntity<TestCase> getById(@Parameter(description = "Case ID") @Size(max = 64) @PathVariable String id) {
        TestCase testCase = testCaseService.getById(id);
        if (testCase == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).build();
        }
        testCaseService.fillLastReportStatus(testCase);
        return ResponseEntity.ok(testCase);
    }

    @Operation(summary = "Get test case cache")
    @GetMapping(value = "/{id}/cache", produces = MediaType.TEXT_PLAIN_VALUE)
    public ResponseEntity<String> getCache(@Size(max = 64) @PathVariable String id,
                                           Authentication authentication) {
        Long userId = authentication != null ? (Long) authentication.getPrincipal() : null;
        // DB 优先；DB 无缓存时回源执行引擎磁盘缓存并回填（保证看到最新缓存）
        String cache = testCaseService.getCacheWithFallback(id, userId);
        if (cache == null) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(cache);
    }

    @Operation(summary = "Get test case caches", description = "Legacy single cache plus environment shards (parameterized cases).")
    @GetMapping("/{id}/caches")
    public ResponseEntity<?> getCaches(@Parameter(description = "Case ID") @Size(max = 64) @PathVariable String id) {
        TestCase testCase = testCaseService.getById(id);
        if (testCase == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "Test case not found"));
        }
        List<Map<String, String>> shards = new ArrayList<>();
        for (CaseCache c : testCaseService.listShardedCaches(id)) {
            shards.add(Map.of("cacheKey", c.getCacheKey(), "content", c.getContent() == null ? "" : c.getContent()));
        }
        Map<String, Object> body = new HashMap<>();
        body.put("caseId", id);
        body.put("cacheContent", testCase.getCacheContent() == null ? "" : testCase.getCacheContent());
        body.put("shards", shards);
        return ResponseEntity.ok(body);
    }

    @Operation(summary = "Delete the legacy single case cache")
    @DeleteMapping("/{id}/cache")
    public ResponseEntity<?> deleteCache(@Parameter(description = "Case ID") @Size(max = 64) @PathVariable String id) {
        if (testCaseService.getById(id) == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "Test case not found"));
        }
        testCaseService.clearSingleCache(id);
        return ResponseEntity.ok(Map.of("success", true));
    }

    @Operation(summary = "Delete one sharded case cache", description = "Delete a single environment shard (cacheKey = env_{envId} / base).")
    @DeleteMapping("/{id}/caches/{cacheKey}")
    public ResponseEntity<?> deleteCacheShard(
            @Parameter(description = "Case ID") @Size(max = 64) @PathVariable String id,
            @Parameter(description = "Cache shard key") @Size(max = 64) @PathVariable String cacheKey) {
        if (testCaseService.getById(id) == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "Test case not found"));
        }
        if (!cacheKey.matches("[A-Za-z0-9_-]{1,64}")) {
            return ResponseEntity.badRequest().body(Map.of("error", "Invalid cache key"));
        }
        testCaseService.deleteShardedCache(id, cacheKey);
        return ResponseEntity.ok(Map.of("success", true));
    }

    @Operation(summary = "Delete all case caches", description = "Clear both the legacy single cache and every environment shard.")
    @DeleteMapping("/{id}/caches")
    public ResponseEntity<?> deleteAllCaches(@Parameter(description = "Case ID") @Size(max = 64) @PathVariable String id) {
        if (testCaseService.getById(id) == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "Test case not found"));
        }
        testCaseService.clearAllCaches(id);
        return ResponseEntity.ok(Map.of("success", true));
    }

    @Operation(summary = "Preview the final Midscene script dispatched to execute service")
    @GetMapping("/{id}/final-script")
    public ResponseEntity<?> getFinalScript(@Parameter(description = "Case ID") @Size(max = 64) @PathVariable String id) {
        try {
            FinalScriptPreview preview = caseExecutionService.previewFinalScript(id);
            return ResponseEntity.ok(preview);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", e.getMessage()));
        }
    }

    @Operation(summary = "Create test case")
    @PostMapping
    public ResponseEntity<?> create(@Parameter(description = "Case payload") @Valid @RequestBody TestCase testCase,
                                    Authentication authentication) {
        // 用例变量（caseVariables，嵌套 JSON；不传 = 没有）：保留名 / 结构非法 → 400
        try {
            testCaseService.applyCaseVariables(testCase, testCase.getCaseVariables(), testCase.getCaseVariableSources());
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
        // 用例执行环境（用例级字段，仅对该用例生效）：空 = 不使用环境；必须属于用例所在项目
        try {
            testCase.setEnvironmentId(environmentService.normalizeCaseEnvironment(testCase.getProjectId(), testCase.getEnvironmentId()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
        // 统一步骤列表（steps JSON，唯一真相源）：有 steps 时派生 nlp、固定 NLP、跳过文本标准化
        if (com.smarttesting.platform.util.Steps.hasSteps(testCase.getSteps())) {
            String derivedNlp = com.smarttesting.platform.util.Steps.deriveNlp(testCase.getSteps());
            if (derivedNlp != null) testCase.setNlp(derivedNlp);
            testCase.setExecutionMode("NLP");
            testCase.setNlpOptimized(true);
        }
        // 步骤补充上下文（stepContexts，JSON 稀疏对象）：严格校验；标准化时保护带 context 的行并重排索引
        Map<Integer, String> normalizedContexts;
        try {
            normalizedContexts = com.smarttesting.platform.util.StepContexts.normalize(
                    testCase.getStepContexts(), com.smarttesting.platform.util.StepContexts.countNonEmptyLines(testCase.getNlp()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
        String normalizedContextsJson = normalizedContexts.isEmpty() ? null
                : com.smarttesting.platform.util.StepContexts.toJsonChecked(normalizedContexts);
        testCase.setStepContexts(normalizedContextsJson);
        // 与 createAndExecute 一致：创建时标准化 NLP 步骤说明（AI 失败自动降级，不阻塞创建）
        // 已由统一 NLP 优化服务（POST /api/platform/nlp/optimize）产出的步骤不再二次标准化，避免改写用户已确认的步骤
        if (!Boolean.TRUE.equals(testCase.getNlpOptimized()) && testCase.getNlp() != null && !testCase.getNlp().isBlank()) {
            if (normalizedContexts.isEmpty()) {
                String standardized = nlpStandardizationService.standardize(testCase.getNlp());
                if (standardized != null && !standardized.isBlank()) {
                    testCase.setNlp(standardized);
                }
            } else {
                NlpStandardizationService.StandardizeResult standardized =
                        nlpStandardizationService.standardizeWithContexts(testCase.getNlp(), normalizedContextsJson);
                if (standardized != null) {
                    if (standardized.getNlp() != null && !standardized.getNlp().isBlank()) {
                        testCase.setNlp(standardized.getNlp());
                    }
                    String remapped = standardized.getStepContexts();
                    testCase.setStepContexts(remapped == null || remapped.equals("{}") ? null : remapped);
                }
            }
        }
        testCase.setNlpOptimized(null);
        testCase.setStatus("PENDING");
        testCase.setDeleted(0);
        Long operatorId = authentication != null ? (Long) authentication.getPrincipal() : null;
        testCase.setCreatedBy(operatorId);
        testCase.setUpdatedBy(operatorId);
        // 变量引用索引：nlp / yaml / script / url 中的 ${路径}（仅与路径有关，与环境无关）
        testCaseService.refreshVariableRefs(testCase);
        testCaseService.save(testCase);
        return ResponseEntity.status(HttpStatus.CREATED).body(testCase);
    }

    @Operation(summary = "Batch standardize NLP of existing cases in a project")
    @PostMapping("/standardize-batch")
    public ResponseEntity<?> standardizeBatch(
            @Parameter(description = "Project ID", required = true) @Size(max = 64) @RequestParam String projectId,
            Authentication authentication) {
        Long userId = authentication != null ? (Long) authentication.getPrincipal() : null;
        String role = authentication != null ?
                authentication.getAuthorities().stream().findFirst()
                        .map(a -> a.getAuthority().replace("ROLE_", "").toLowerCase())
                        .orElse("general") : "general";
        return ResponseEntity.ok(testCaseService.standardizeBatch(projectId, userId, role));
    }

    @Operation(summary = "Migrate legacy NLP cases to unified steps (mechanical, per-line act steps)")
    @PostMapping("/migrate-steps")
    public ResponseEntity<?> migrateSteps(
            @Parameter(description = "Project ID", required = true) @Size(max = 64) @RequestParam String projectId,
            Authentication authentication) {
        Long userId = authentication != null ? (Long) authentication.getPrincipal() : null;
        String role = authentication != null ?
                authentication.getAuthorities().stream().findFirst()
                        .map(a -> a.getAuthority().replace("ROLE_", "").toLowerCase())
                        .orElse("general") : "general";
        return ResponseEntity.ok(testCaseService.migrateNlpToStepsBatch(projectId, userId, role));
    }

    @Operation(summary = "Update test case")
    @PutMapping("/{id}")
    public ResponseEntity<?> update(@Parameter(description = "Case ID") @Size(max = 64) @PathVariable String id,
                                    @Parameter(description = "Case payload") @RequestBody TestCase testCase,
                                    Authentication authentication) {
        TestCase existing = testCaseService.getById(id);
        if (existing == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "Test case not found"));
        }

        if (testCase.getProjectId() != null) existing.setProjectId(testCase.getProjectId());
        if (testCase.getDirectoryId() != null) existing.setDirectoryId(testCase.getDirectoryId());
        // 允许给存量用例绑定/变更/解绑登录方式（空串=解绑为免登录）
        if (testCase.getLoginMethodId() != null) existing.setLoginMethodId(testCase.getLoginMethodId());
        if (testCase.getName() != null) existing.setName(testCase.getName());
        if (testCase.getDescription() != null) existing.setDescription(testCase.getDescription());
        // 执行环境（用例级）：传空串 = 清除（不使用环境）；传值必须属于用例所在项目，否则 400
        // 清除后的字段为 null，updateById 会忽略 null，保存后需显式置空（见 clearEnvironment）
        boolean clearEnvironment = false;
        if (testCase.getEnvironmentId() != null) {
            try {
                String normalized = environmentService.normalizeCaseEnvironment(existing.getProjectId(), testCase.getEnvironmentId());
                clearEnvironment = normalized == null;
                existing.setEnvironmentId(normalized);
            } catch (IllegalArgumentException e) {
                return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
            }
        }
        // 用例变量：不传 = 不修改；传 {} = 清空；保留名 / 结构非法 → 400
        if (testCase.getCaseVariables() != null) {
            try {
                testCaseService.applyCaseVariables(existing, testCase.getCaseVariables(), testCase.getCaseVariableSources());
            } catch (IllegalArgumentException e) {
                return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
            }
        }
        // 统一步骤列表：显式传入则整体替换并派生 nlp（steps 为唯一真相源）；
        // 执行方式不在此强制——保留入参 NLP/CODE 选择（CODE 回放录制脚本，录制由 NLP 执行产出）
        boolean stepsChanged = testCase.getSteps() != null && !testCase.getSteps().equals(existing.getSteps());
        if (testCase.getSteps() != null) {
            existing.setSteps(testCase.getSteps());
            String derivedNlp = com.smarttesting.platform.util.Steps.deriveNlp(testCase.getSteps());
            if (derivedNlp != null) {
                existing.setNlp(derivedNlp);
                testCase.setNlp(derivedNlp);
            }
        }
        // 录制脚本失效检测：nlp / yamlFlow / steps 实际变更 → script_status 置 STALE
        // （脚本内容保留供对照；与登录方式"信息变更→缓存重置"语义一致）
        boolean nlpChanged = testCase.getNlp() != null && !testCase.getNlp().equals(existing.getNlp());
        boolean yamlChanged = testCase.getYamlFlow() != null && !testCase.getYamlFlow().equals(existing.getYamlFlow());
        boolean hasRecordedScript = existing.getScript() != null && !existing.getScript().isBlank()
                && "RECORDED".equalsIgnoreCase(existing.getScriptStatus());
        if ((nlpChanged || yamlChanged || stepsChanged) && hasRecordedScript) {
            existing.setScriptStatus("STALE");
            log.info("[TestCase] nlp/yamlFlow/steps 变更，录制脚本置为 STALE: caseId={}", id);
        }

        // 步骤补充上下文：显式传入则校验后整体替换（{} = 清空）；只改 nlp 时按行匹配迁移旧上下文
        String providedContexts = testCase.getStepContexts();
        String nextStepContexts = existing.getStepContexts();
        boolean contextsUpdated = false;
        try {
            String finalNlpForContexts = testCase.getNlp() != null ? testCase.getNlp() : existing.getNlp();
            if (providedContexts != null) {
                Map<Integer, String> normalized = com.smarttesting.platform.util.StepContexts.normalize(
                        providedContexts, com.smarttesting.platform.util.StepContexts.countNonEmptyLines(finalNlpForContexts));
                nextStepContexts = com.smarttesting.platform.util.StepContexts.toJsonChecked(normalized);
                contextsUpdated = true;
            } else if (nlpChanged) {
                String oldContexts = existing.getStepContexts();
                boolean hadContexts = oldContexts != null && !oldContexts.isBlank() && !oldContexts.equals("{}");
                if (hadContexts) {
                    nextStepContexts = com.smarttesting.platform.util.StepContexts.migrateJson(
                            oldContexts, existing.getNlp(), finalNlpForContexts);
                    contextsUpdated = true;
                }
            }
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }

        if (testCase.getNlp() != null) existing.setNlp(testCase.getNlp());
        if (contextsUpdated) existing.setStepContexts(nextStepContexts == null ? "{}" : nextStepContexts);
        if (testCase.getYamlFlow() != null) existing.setYamlFlow(testCase.getYamlFlow());
        if (testCase.getExecutionMode() != null) existing.setExecutionMode(testCase.getExecutionMode());
        if (testCase.getExecutionConfig() != null) existing.setExecutionConfig(testCase.getExecutionConfig());
        if (testCase.getScript() != null) existing.setScript(testCase.getScript());
        if (testCase.getUrl() != null) existing.setUrl(testCase.getUrl());
        if (testCase.getStatus() != null) existing.setStatus(testCase.getStatus());
        if (testCase.getAiConfigSnapshot() != null) existing.setAiConfigSnapshot(testCase.getAiConfigSnapshot());
        if (testCase.getHtmlReportPath() != null) existing.setHtmlReportPath(testCase.getHtmlReportPath());
        if (testCase.getFullReportPath() != null) existing.setFullReportPath(testCase.getFullReportPath());
        if (testCase.getCacheContent() != null) existing.setCacheContent(testCase.getCacheContent());
        existing.setUpdatedBy(authentication != null ? (Long) authentication.getPrincipal() : null);

        testCaseService.refreshVariableRefs(existing);
        testCaseService.updateById(existing);
        if (clearEnvironment) testCaseService.clearEnvironment(id);
        return ResponseEntity.ok(testCaseService.getById(id));
    }

    @Operation(summary = "Delete test case")
    @DeleteMapping("/{id}")
    public ResponseEntity<?> delete(@Parameter(description = "Case ID") @Size(max = 64) @PathVariable String id) {
        if (testCaseService.getById(id) == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "Test case not found"));
        }
        testCaseService.removeById(id);
        // 同步清理分片缓存（含占位符用例按环境保存的多份缓存）
        testCaseService.deleteShardedCaches(id);
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "Convert NLP to action steps")
    @PostMapping("/nlp-to-actions")
    public ResponseEntity<?> nlpToActions(@Valid @RequestBody NlpRequest body) {
        try {
            List<ActionStep> steps = yamlGeneratorService.nlpToActions(body.getNlp().trim());
            return ResponseEntity.ok(steps);
        } catch (RuntimeException e) {
            log.error("[TestCase] Failed to convert NLP to actions", e);
            return ResponseEntity.internalServerError().body(Map.of("error", e.getMessage()));
        }
    }

    @Operation(summary = "Stream YAML generation")
    @PostMapping(value = "/nlp-to-yaml/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public ResponseEntity<SseEmitter> nlpToYamlStream(@Valid @RequestBody NlpRequest body) {
        SseEmitter emitter = new SseEmitter(0L);
        String nlp = body.getNlp();
        String stepContexts = body.getStepContexts();
        // 步骤上下文：生成 YAML 前严格校验（超限/越界直接 400），注入对应 flow item 的 context 字段
        if (stepContexts != null && !stepContexts.isBlank()) {
            try {
                Map<Integer, String> normalized = com.smarttesting.platform.util.StepContexts.normalize(
                        stepContexts, com.smarttesting.platform.util.StepContexts.countNonEmptyLines(nlp));
                stepContexts = normalized.isEmpty() ? null : com.smarttesting.platform.util.StepContexts.toJsonChecked(normalized);
            } catch (IllegalArgumentException e) {
                return ResponseEntity.badRequest().build();
            }
        } else {
            stepContexts = null;
        }
        final String stepContextsForPrompt = stepContexts;
        HttpHeaders headers = new HttpHeaders();
        headers.setCacheControl("no-cache, no-transform");
        headers.set("X-Accel-Buffering", "no");
        headers.set("Connection", "keep-alive");

        ScheduledExecutorService heartbeatExecutor = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread thread = new Thread(r, "yaml-generation-heartbeat");
            thread.setDaemon(true);
            return thread;
        });
        try {
            emitter.send(SseEmitter.event().name("started").data("AI generation started"));
        } catch (Exception e) {
            heartbeatExecutor.shutdownNow();
            emitter.completeWithError(e);
            return ResponseEntity.internalServerError().headers(headers).body(emitter);
        }
        ScheduledFuture<?> heartbeat = heartbeatExecutor.scheduleAtFixedRate(() -> {
            try {
                emitter.send(SseEmitter.event().name("ping").data("keepalive"));
            } catch (Exception e) {
                log.debug("[YamlStream] client disconnected", e);
            }
        }, 10, 10, TimeUnit.SECONDS);
        emitter.onCompletion(() -> {
            heartbeat.cancel(true);
            heartbeatExecutor.shutdownNow();
        });
        emitter.onTimeout(() -> {
            heartbeat.cancel(true);
            heartbeatExecutor.shutdownNow();
        });
        new Thread(() -> {
            try {
                log.info("[YamlStream] start, nlpLength={}", nlp.trim().length());
                String yaml = yamlGeneratorService.generateYamlStream(nlp.trim(), stepContextsForPrompt,
                        reasoning -> {
                            try {
                                emitter.send(SseEmitter.event().name("reasoning").data(reasoning));
                            } catch (Exception e) {
                                throw new RuntimeException(e);
                            }
                        },
                        chunk -> {
                            try {
                                emitter.send(SseEmitter.event().name("chunk").data(chunk));
                            } catch (Exception e) {
                                throw new RuntimeException(e);
                            }
                        });
                emitter.send(SseEmitter.event().name("complete").data(yaml));
                emitter.complete();
                log.info("[YamlStream] completed, yamlLength={}", yaml.length());
            } catch (Exception e) {
                log.error("[YamlStream] failed", e);
                try {
                    emitter.send(SseEmitter.event().name("error").data(e.getMessage()));
                } catch (Exception ignored) {
                }
                emitter.completeWithError(e);
            } finally {
                heartbeat.cancel(true);
                heartbeatExecutor.shutdownNow();
            }
        }, "yaml-generation-stream").start();
        return ResponseEntity.ok().headers(headers).contentType(MediaType.TEXT_EVENT_STREAM).body(emitter);
    }

    @Operation(summary = "Stream structured steps generation (conservative; falls back to mechanical act steps on AI failure)")
    @PostMapping(value = "/nlp-to-steps/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public ResponseEntity<SseEmitter> nlpToStepsStream(@Valid @RequestBody NlpRequest body) {
        SseEmitter emitter = new SseEmitter(0L);
        String nlp = body.getNlp();
        HttpHeaders headers = new HttpHeaders();
        headers.setCacheControl("no-cache, no-transform");
        headers.set("X-Accel-Buffering", "no");
        headers.set("Connection", "keep-alive");
        ScheduledExecutorService heartbeatExecutor = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread thread = new Thread(r, "steps-generation-heartbeat");
            thread.setDaemon(true);
            return thread;
        });
        try {
            emitter.send(SseEmitter.event().name("started").data("AI steps generation started"));
        } catch (Exception e) {
            heartbeatExecutor.shutdownNow();
            emitter.completeWithError(e);
            return ResponseEntity.internalServerError().headers(headers).body(emitter);
        }
        ScheduledFuture<?> heartbeat = heartbeatExecutor.scheduleAtFixedRate(() -> {
            try { emitter.send(SseEmitter.event().name("ping").data("keepalive")); }
            catch (Exception e) { log.debug("[StepsStream] client disconnected", e); }
        }, 10, 10, TimeUnit.SECONDS);
        emitter.onCompletion(() -> { heartbeat.cancel(true); heartbeatExecutor.shutdownNow(); });
        emitter.onTimeout(() -> { heartbeat.cancel(true); heartbeatExecutor.shutdownNow(); });
        new Thread(() -> {
            try {
                String stepsJson;
                try {
                    stepsJson = yamlGeneratorService.generateStepsStream(nlp.trim(),
                            reasoning -> { try { emitter.send(SseEmitter.event().name("reasoning").data(reasoning)); } catch (Exception e) { throw new RuntimeException(e); } },
                            chunk -> { try { emitter.send(SseEmitter.event().name("chunk").data(chunk)); } catch (Exception e) { throw new RuntimeException(e); } });
                } catch (Exception aiErr) {
                    // AI 不可用/失败降级：机械迁移为 act 步（保守，宁可留 NL）
                    log.warn("[StepsStream] AI 生成失败，降级为机械 act 步: {}", aiErr.getMessage());
                    stepsJson = com.smarttesting.platform.util.Steps.toJson(
                            com.smarttesting.platform.util.Steps.migrateFromNlp(nlp.trim()));
                    emitter.send(SseEmitter.event().name("fallback").data("AI 不可用，已按行降级为自然语言步骤"));
                }
                emitter.send(SseEmitter.event().name("complete").data(stepsJson));
                emitter.complete();
            } catch (Exception e) {
                log.error("[StepsStream] failed", e);
                try { emitter.send(SseEmitter.event().name("error").data(e.getMessage())); } catch (Exception ignored) { }
                emitter.completeWithError(e);
            } finally {
                heartbeat.cancel(true);
                heartbeatExecutor.shutdownNow();
            }
        }, "steps-generation-stream").start();
        return ResponseEntity.ok().headers(headers).contentType(MediaType.TEXT_EVENT_STREAM).body(emitter);
    }

    @Operation(summary = "Batch delete test cases")
    @PostMapping("/batch-delete")
    public ResponseEntity<?> batchDelete(@Parameter(description = "Case ID list") @Valid @RequestBody IdsRequest body) {
        int deleted = testCaseService.batchDelete(body.getIds());
        for (String id : body.getIds()) testCaseService.deleteShardedCaches(id);
        return ResponseEntity.ok(Map.of("deleted", deleted));
    }

    /**
     * 变量引用关系：变量路径 → 引用它的用例（只读 test_cases.variable_refs 一列，精确按路径匹配）。
     * 引用只与叶子路径有关、与环境无关，因此一次返回整份项目级的映射，前端自行按当前环境的叶子取用。
     */
    @Operation(summary = "Variable usage: variable path → referencing cases")
    @GetMapping("/variable-usage")
    public ResponseEntity<?> variableUsage(
            @Parameter(description = "Project ID", required = true) @Size(max = 64) @RequestParam String projectId) {
        Map<String, List<Map<String, Object>>> usages = testCaseService.variableUsage(projectId);
        Map<String, Object> body = new java.util.LinkedHashMap<>();
        body.put("usages", usages);
        body.put("paths", usages.size());
        return ResponseEntity.ok(body);
    }

    /**
     * 重建变量引用列：存量用例补齐 / 索引漂移兜底（逐条重算，运维入口）。
     */
    @Operation(summary = "Rebuild variable refs of a project")
    @PostMapping("/rebuild-variable-refs")
    public ResponseEntity<?> rebuildVariableRefs(
            @Parameter(description = "Project ID", required = true) @Size(max = 64) @RequestParam String projectId) {
        int updated = testCaseService.rebuildVariableRefs(projectId);
        return ResponseEntity.ok(Map.of("updated", updated));
    }
}
