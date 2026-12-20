package com.smarttesting.platform.controller;

import com.smarttesting.platform.service.LoginMethodService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import javax.annotation.Resource;
import javax.validation.constraints.Size;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 执行引擎回传登录缓存内容的内部接口。
 * 校验顺序与用例缓存回传接口（{@link InternalCacheController}）一致：ID 格式 → token → 大小 → 存在性。
 */
@RestController
@RequestMapping("/api/platform/internal/login-caches")
@Tag(name = "Internal Login Caches", description = "Internal login cache upload APIs")
@Validated
public class InternalLoginCacheController {
    private static final Pattern ID = Pattern.compile("[A-Za-z0-9_-]{1,128}");

    @Value("${reports.upload-token}") private String uploadToken;
    @Value("${reports.max-upload-size:52428800}") private long maxUploadSize;
    @Resource private LoginMethodService loginMethodService;

    @Operation(summary = "Upload login cache content")
    @PutMapping(value = "/{loginMethodId}", consumes = MediaType.TEXT_PLAIN_VALUE)
    public ResponseEntity<?> upload(@Size(max = 64) @PathVariable String loginMethodId,
            @RequestHeader(value = "X-Report-Upload-Token", required = false) String token,
            @RequestBody byte[] content) {
        if (!ID.matcher(loginMethodId).matches()) {
            return ResponseEntity.badRequest().body(Map.of("error", "Invalid login method ID"));
        }
        if (!uploadToken.equals(token)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("error", "Invalid upload token"));
        }
        if (content.length > maxUploadSize) {
            return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE).body(Map.of("error", "Invalid cache size"));
        }
        if (loginMethodService.getById(loginMethodId) == null) {
            return ResponseEntity.notFound().build();
        }
        loginMethodService.updateCacheContent(loginMethodId, new String(content, StandardCharsets.UTF_8));
        return ResponseEntity.ok(Map.of("success", true));
    }
}
