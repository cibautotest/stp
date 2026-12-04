package com.smarttesting.platform.model;

import com.smarttesting.platform.entity.LoginMethod;
import javax.validation.Validation;
import javax.validation.Validator;
import javax.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 登录方式请求体校验回归测试
 *
 * 背景：详情页“保存并应用”曾返回 {"errors":["projectId: projectId is required"]}，
 * 根因是实体 projectId 带 @NotBlank，而更新请求只提交业务字段。
 * 修复后 projectId 的必填校验移至 LoginMethodService.createMethod，实体层面不再拦截。
 */
class LoginMethodValidationTest {

    private static ValidatorFactory factory;
    private static Validator validator;

    @BeforeAll
    static void setUp() {
        factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    @AfterAll
    static void tearDown() {
        if (factory != null) {
            factory.close();
        }
    }

    @Test
    @DisplayName("更新载荷不带 projectId 时校验通过（复现原 400 的修复）")
    void updatePayloadWithoutProjectIdPassesValidation() {
        LoginMethod patch = new LoginMethod();
        patch.setId("m1");
        patch.setType("local");
        patch.setName("local登录-u1");
        patch.setUsername("u1");
        patch.setLoginUrl("https://sso.example.com/login");

        assertThat(validator.validate(patch))
                .as("更新请求缺少 projectId 不应再被 Bean Validation 拦截")
                .isEmpty();
    }

    @Test
    @DisplayName("仅带 id 的最小载荷：其余字段可报错，但绝不能出现 projectId")
    void projectIdNeverReportedByValidation() {
        LoginMethod patch = new LoginMethod();
        patch.setId("m1");

        assertThat(validator.validate(patch))
                .extracting(v -> v.getPropertyPath().toString())
                .doesNotContain("projectId");
    }
}
