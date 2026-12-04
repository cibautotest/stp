package com.smarttesting.platform.controller;

import com.smarttesting.platform.entity.Project;
import com.smarttesting.platform.entity.User;
import com.smarttesting.platform.model.CaptchaResponse;
import com.smarttesting.platform.model.LoginRequest;
import com.smarttesting.platform.model.ProjectOptionResponse;
import com.smarttesting.platform.model.RegisterRequest;
import com.smarttesting.platform.model.UserSettingsRequest;
import com.smarttesting.platform.service.AuthService;
import com.smarttesting.platform.service.CaptchaService;
import com.smarttesting.platform.service.ProjectService;
import com.smarttesting.platform.service.RegistrationService;
import com.smarttesting.platform.service.UserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import javax.annotation.Resource;
import javax.servlet.http.HttpServletResponse;
import javax.validation.Valid;
import javax.validation.constraints.Max;
import javax.validation.constraints.Min;
import javax.validation.constraints.Size;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Tag(name = "Auth", description = "Login and current user APIs")
@RestController
@RequestMapping("/api/platform/auth")
@Validated
public class AuthController {

    @Resource
    private AuthService authService;

    @Resource
    private UserService userService;

    @Resource
    private CaptchaService captchaService;

    @Resource
    private ProjectService projectService;

    @Resource
    private RegistrationService registrationService;

    @Operation(summary = "Search projects for self-service registration", description = "Public endpoint: only id/name/description are exposed")
    @GetMapping("/register/projects")
    public ResponseEntity<List<ProjectOptionResponse>> registerProjects(
            @Parameter(description = "Project name keyword", schema = @Schema(maxLength = 100)) @Size(max = 100) @RequestParam(required = false) String name,
            @Parameter(description = "Max results", schema = @Schema(minimum = "1", maximum = "50")) @Min(1) @Max(50) @RequestParam(defaultValue = "20") int size) {
        List<Project> projects = projectService.searchActive(name, size);
        return ResponseEntity.ok(projects.stream()
                .map(p -> new ProjectOptionResponse(p.getId(), p.getName(), p.getDescription()))
                .collect(Collectors.toList()));
    }

    @Operation(summary = "Self-service user registration", description = "Creates a general user and assigns the selected projects")
    @PostMapping("/register")
    public ResponseEntity<?> register(@Valid @RequestBody RegisterRequest body) {
        try {
            User user = registrationService.register(body);
            user.setPassword(null);
            Map<String, Object> result = new HashMap<>(toUserInfo(user));
            result.put("projectIds", RegistrationService.normalizeProjectIds(body.getProjectIds()));
            return ResponseEntity.status(HttpStatus.CREATED).body(result);
        } catch (IllegalStateException e) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("error", e.getMessage()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of("error", e.getMessage()));
        }
    }

    @Operation(summary = "Generate image captcha for login")
    @GetMapping("/captcha")
    public ResponseEntity<CaptchaResponse> captcha() {
        return ResponseEntity.ok(captchaService.generate());
    }

    @Operation(summary = "Login")
    @PostMapping("/login")
    public ResponseEntity<?> login(@Valid @RequestBody LoginRequest body, HttpServletResponse response) {
        // 验证码校验（可选语义：带 captchaKey 的客户端——平台前端登录页——强校验；
        // 不带的客户端——Chrome 插件等——跳过，保持兼容）
        if (body.getCaptchaKey() != null && !body.getCaptchaKey().isBlank()) {
            if (!captchaService.verify(body.getCaptchaKey(), body.getCaptchaCode())) {
                return ResponseEntity.status(400).body(Map.of("error", "验证码错误或已过期"));
            }
        }
        Map<String, Object> result = authService.login(body.getUsername(), body.getPassword(), response);
        if (result == null) {
            return ResponseEntity.status(401).body(Map.of("error", "Invalid username or password"));
        }
        return ResponseEntity.ok(result);
    }

    @Operation(summary = "Get current user")
    @GetMapping("/me")
    public ResponseEntity<?> me(Authentication authentication) {
        if (authentication == null) {
            return ResponseEntity.status(401).body(Map.of("error", "Unauthorized"));
        }

        Long userId = (Long) authentication.getPrincipal();
        User user = userService.getById(userId);
        if (user == null) {
            return ResponseEntity.status(401).body(Map.of("error", "User not found"));
        }

        return ResponseEntity.ok(toUserInfo(user));
    }

    @Operation(summary = "Update current user settings")
    @PutMapping("/me/settings")
    public ResponseEntity<?> updateMySettings(Authentication authentication, @Valid @RequestBody UserSettingsRequest body) {
        if (authentication == null) {
            return ResponseEntity.status(401).body(Map.of("error", "Unauthorized"));
        }

        Long userId = (Long) authentication.getPrincipal();
        User user = userService.getById(userId);
        if (user == null) {
            return ResponseEntity.status(401).body(Map.of("error", "User not found"));
        }

        if (body.getExecuteServiceUrl() != null) {
            user.setExecuteServiceUrl(body.getExecuteServiceUrl().trim());
        }
        if (body.getDisplayName() != null) {
            String displayName = body.getDisplayName().trim();
            if (!displayName.isBlank()) {
                user.setDisplayName(displayName);
            }
        }

        userService.updateById(user);
        return ResponseEntity.ok(toUserInfo(user));
    }

    @Operation(summary = "Logout")
    @PostMapping("/logout")
    public ResponseEntity<?> logout(HttpServletResponse response) {
        response.setHeader("Set-Cookie", "token=; Max-Age=0; Path=/; HttpOnly; SameSite=Strict");
        return ResponseEntity.ok(Map.of("message", "Logged out"));
    }

    private Map<String, Object> toUserInfo(User user) {
        Map<String, Object> userInfo = new HashMap<>();
        userInfo.put("id", user.getId());
        userInfo.put("username", user.getUsername());
        userInfo.put("displayName", user.getDisplayName());
        userInfo.put("role", user.getRole());
        userInfo.put("status", user.getStatus());
        userInfo.put("executeServiceUrl", user.getExecuteServiceUrl());
        userInfo.put("createdAt", user.getCreatedAt());
        return userInfo;
    }
}
