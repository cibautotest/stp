package com.smarttesting.platform.controller;

import com.smarttesting.platform.entity.Environment;
import com.smarttesting.platform.model.ParameterizeApplyRequest;
import com.smarttesting.platform.model.ParameterizeSelection;
import com.smarttesting.platform.service.EnvironmentService;
import com.smarttesting.platform.util.VariablePath;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import com.smarttesting.platform.model.ParameterizeProposeRequest;
import com.smarttesting.platform.service.NlpParameterizationService;
import com.smarttesting.platform.service.ProjectService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.annotation.Resource;
import javax.validation.Valid;
import java.util.Map;

/**
 * NLP 自动参数化：propose 计算替换候选（本地精确匹配 + AI 语义补充），apply 按勾选结果套用到 NLP 与 YAML。
 */
@Slf4j
@Tag(name = "Parameterization", description = "AI parameterization of business NLP against environment variables")
@RestController
@RequestMapping("/api/platform/parameterize")
@Validated
public class ParameterizationController {

    @Resource
    private NlpParameterizationService nlpParameterizationService;

    @Resource
    private ProjectService projectService;

    @Resource
    private EnvironmentService environmentService;

    @Operation(summary = "Propose parameterization candidates",
            description = "Find literal environment variable values (and AI-suggested phrases) in the business NLP. AI failure degrades to exact matches only.")
    @PostMapping("/propose")
    public ResponseEntity<?> propose(@Valid @RequestBody ParameterizeProposeRequest request) {
        if (projectService.getById(request.getProjectId()) == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "Project not found"));
        }
        try {
            return ResponseEntity.ok(nlpParameterizationService.proposeFor(
                    request.getProjectId(), request.getEnvironmentId(), request.getNlp().trim(), request.getCaseVariables()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @Operation(summary = "Propose parameterization candidates without the model",
            description = "Literal environment variable values only (millisecond-level). Used by the optimization workbench to re-scan the optimized steps "
                    + "after the user switches the execution environment.")
    @PostMapping("/propose/local")
    public ResponseEntity<?> proposeLocal(@Valid @RequestBody ParameterizeProposeRequest request) {
        if (projectService.getById(request.getProjectId()) == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "Project not found"));
        }
        try {
            return ResponseEntity.ok(nlpParameterizationService.localPropose(
                    request.getNlp().trim(),
                    environmentService.resolveEffective(request.getProjectId(), request.getEnvironmentId()),
                    request.getCaseVariables()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @Operation(summary = "Propose parameterization candidates (SSE)",
            description = "Streams the process: exact (literal matches, immediate) → variables (what is sent to the model) → reasoning* (model thinking) → ai (mappings with verdicts) → complete. AI failure only affects semantic suggestions.")
    @PostMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public ResponseEntity<SseEmitter> stream(@Valid @RequestBody ParameterizeProposeRequest request) {
        SseEmitter emitter = new SseEmitter(0L);
        HttpHeaders headers = new HttpHeaders();
        headers.setCacheControl("no-cache, no-transform");
        headers.set("X-Accel-Buffering", "no");
        headers.set("Connection", "keep-alive");

        if (projectService.getById(request.getProjectId()) == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(emitter);
        }
        ScheduledExecutorService heartbeatExecutor = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread thread = new Thread(r, "parameterize-heartbeat");
            thread.setDaemon(true);
            return thread;
        });
        ScheduledFuture<?> heartbeat = heartbeatExecutor.scheduleAtFixedRate(() -> {
            try {
                emitter.send(SseEmitter.event().name("ping").data("keepalive"));
            } catch (Exception e) {
                log.debug("[ParameterizeStream] client disconnected", e);
            }
        }, 10, 10, TimeUnit.SECONDS);
        Runnable finish = () -> {
            heartbeat.cancel(true);
            heartbeatExecutor.shutdownNow();
        };
        emitter.onCompletion(finish);
        emitter.onTimeout(finish);
        emitter.onError(t -> finish.run());

        String nlp = request.getNlp().trim();
        new Thread(() -> {
            try {
                emitter.send(SseEmitter.event().name("started").data("parameterization started"));
                Environment env = environmentService.resolveEffective(request.getProjectId(), request.getEnvironmentId());
                NlpParameterizationService.Proposal p = nlpParameterizationService.proposeStreaming(nlp, env, request.getCaseVariables(), (name, data) -> {
                    try {
                        emitter.send(SseEmitter.event().name(name).data(data));
                    } catch (Exception e) {
                        throw new RuntimeException(e);
                    }
                });
                if (env != null) {
                    p.setEnvironmentId(env.getId());
                    p.setEnvironmentName(env.getName());
                }
                emitter.send(SseEmitter.event().name("complete").data(p));
                emitter.complete();
            } catch (Exception e) {
                log.error("[ParameterizeStream] failed", e);
                try {
                    emitter.send(SseEmitter.event().name("error").data(e.getMessage() == null ? "参数化失败" : e.getMessage()));
                } catch (Exception ignored) {
                }
                emitter.completeWithError(e);
            } finally {
                finish.run();
            }
        }, "parameterize-stream").start();
        return ResponseEntity.ok().headers(headers).contentType(MediaType.TEXT_EVENT_STREAM).body(emitter);
    }

    @Operation(summary = "Apply selected parameterization mappings",
            description = "Replace the selected occurrences in nlp (and every occurrence in yamlScript) with ${variable}. Pure function: no DB, no AI.")
    @PostMapping("/apply")
    public ResponseEntity<?> apply(@Valid @RequestBody ParameterizeApplyRequest request) {
        // variable 是环境变量路径（如 贷款[0].参贷人[1].手机号码），语法由 VariablePath 统一校验
        if (request.getSelections() != null) {
            for (ParameterizeSelection selection : request.getSelections()) {
                if (selection == null || selection.getVariable() == null) continue;
                String reason = VariablePath.invalidReason(selection.getVariable().trim());
                if (reason != null) {
                    return ResponseEntity.badRequest().body(Map.of("error",
                            "变量路径不合法: " + selection.getVariable() + "（" + reason + "）"));
                }
            }
        }
        return ResponseEntity.ok(nlpParameterizationService.apply(
                request.getNlp(), request.getYamlScript(), request.getSelections()));
    }
}
