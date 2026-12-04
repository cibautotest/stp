package com.smarttesting.platform.model;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import javax.validation.constraints.NotBlank;
import javax.validation.constraints.NotEmpty;
import javax.validation.constraints.Pattern;
import javax.validation.constraints.Size;
import java.util.List;

/**
 * 登录页自助注册请求
 */
@Data
@Schema(description = "Self-service registration request")
public class RegisterRequest {

    @NotBlank(message = "username is required")
    @Size(min = 3, max = 50, message = "username length must be 3-50")
    @Pattern(regexp = "^[A-Za-z0-9_.-]+$", message = "username can only contain letters, numbers, underscore, dot and hyphen")
    @Schema(description = "Username", example = "tester01", requiredMode = Schema.RequiredMode.REQUIRED, minLength = 3, maxLength = 50)
    private String username;

    @NotBlank(message = "password is required")
    @Size(min = 6, max = 128, message = "password length must be 6-128")
    @Schema(description = "Password", requiredMode = Schema.RequiredMode.REQUIRED, minLength = 6, maxLength = 128)
    private String password;

    @NotBlank(message = "confirmPassword is required")
    @Size(min = 6, max = 128, message = "confirmPassword length must be 6-128")
    @Schema(description = "Password confirmation", requiredMode = Schema.RequiredMode.REQUIRED, minLength = 6, maxLength = 128)
    private String confirmPassword;

    @NotEmpty(message = "projectIds is required")
    @Size(max = 50, message = "projectIds size must be at most 50")
    @Schema(description = "Accessible project ID list", requiredMode = Schema.RequiredMode.REQUIRED)
    private List<@Size(max = 64, message = "projectId length must be at most 64") String> projectIds;
}
