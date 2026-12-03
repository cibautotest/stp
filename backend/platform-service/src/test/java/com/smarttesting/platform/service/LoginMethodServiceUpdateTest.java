package com.smarttesting.platform.service;

import com.smarttesting.platform.entity.LoginMethod;
import com.smarttesting.platform.mapper.LoginMethodMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * LoginMethodService 创建/更新行为单测（Mapper 全部 Mock）
 * 覆盖点：更新缺 projectId 沿用原值（修复“保存并应用”400）、创建缺 projectId 报错、创建默认启用
 */
@ExtendWith(MockitoExtension.class)
class LoginMethodServiceUpdateTest {

    @Mock
    private LoginMethodMapper loginMethodMapper;

    @Mock
    private TestCaseService testCaseService;

    @InjectMocks
    private LoginMethodService loginMethodService;

    @Test
    @DisplayName("更新时未带 projectId，沿用库中原值而不是报错")
    void updateKeepsStoredProjectId() {
        LoginMethod existing = new LoginMethod();
        existing.setId("m1");
        existing.setProjectId("p1");
        existing.setType("local");
        existing.setLoginUrl("https://sso.example.com/login");
        when(loginMethodMapper.selectById("m1")).thenReturn(existing);

        LoginMethod patch = new LoginMethod();
        patch.setId("m1");
        patch.setType("local");
        patch.setName("local登录-u2");
        patch.setUsername("u2");

        loginMethodService.updateMethod(patch);

        ArgumentCaptor<LoginMethod> captor = ArgumentCaptor.forClass(LoginMethod.class);
        verify(loginMethodMapper).updateById(captor.capture());
        assertThat(captor.getValue().getProjectId()).isEqualTo("p1");
    }

    @Test
    @DisplayName("创建时缺少 projectId 仍然拒绝")
    void createRequiresProjectId() {
        LoginMethod method = new LoginMethod();
        method.setType("local");

        assertThatThrownBy(() -> loginMethodService.createMethod(method))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("projectId");
    }

    @Test
    @DisplayName("创建时未指定 enabled 默认启用")
    void createDefaultsToEnabled() {
        LoginMethod method = new LoginMethod();
        method.setProjectId("p1");
        method.setType("local");
        method.setName("local登录-u1");

        loginMethodService.createMethod(method);

        ArgumentCaptor<LoginMethod> captor = ArgumentCaptor.forClass(LoginMethod.class);
        verify(loginMethodMapper).insert(captor.capture());
        assertThat(captor.getValue().getEnabled()).isEqualTo(1);
        assertThat(captor.getValue().getCacheStatus()).isEqualTo("uncached");
    }
}
