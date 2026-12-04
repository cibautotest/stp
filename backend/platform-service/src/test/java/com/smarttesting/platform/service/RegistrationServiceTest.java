package com.smarttesting.platform.service;

import com.smarttesting.platform.entity.Project;
import com.smarttesting.platform.entity.User;
import com.smarttesting.platform.model.RegisterRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * RegistrationService 纯逻辑单测（DB 全部 Mock）
 * 覆盖点：密码一致性、用户名重复、项目 ID 归一化、项目有效性校验、默认角色/状态
 */
@ExtendWith(MockitoExtension.class)
class RegistrationServiceTest {

    @Mock
    private UserService userService;

    @Mock
    private ProjectService projectService;

    @InjectMocks
    private RegistrationService registrationService;

    private RegisterRequest request(String username, String password, String confirmPassword, List<String> projectIds) {
        RegisterRequest r = new RegisterRequest();
        r.setUsername(username);
        r.setPassword(password);
        r.setConfirmPassword(confirmPassword);
        r.setProjectIds(projectIds);
        return r;
    }

    private Project project(String id, String name) {
        Project p = new Project();
        p.setId(id);
        p.setName(name);
        return p;
    }

    @Test
    @DisplayName("两次密码不一致 → IllegalArgumentException，且不触碰用户/项目数据")
    void register_passwordMismatch() {
        RegisterRequest req = request("tester", "123456", "654321", Collections.singletonList("p1"));

        assertThatThrownBy(() -> registrationService.register(req))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("两次输入的密码不一致");

        verifyNoInteractions(userService, projectService);
    }

    @Test
    @DisplayName("用户名已存在 → IllegalStateException（控制器映射 409）")
    void register_usernameExists() {
        RegisterRequest req = request("tester", "123456", "123456", Collections.singletonList("p1"));
        when(userService.getByUsername("tester")).thenReturn(new User());

        assertThatThrownBy(() -> registrationService.register(req))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("用户名已存在");

        verify(userService, never()).registerUser(any(), anyString(), anyList());
    }

    @Test
    @DisplayName("项目列表全为空白 → 提示至少选择一个项目")
    void register_blankProjectIds() {
        RegisterRequest req = request("tester", "123456", "123456", Arrays.asList("  ", null));

        assertThatThrownBy(() -> registrationService.register(req))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("请至少选择一个所属项目");

        verify(userService, never()).registerUser(any(), anyString(), anyList());
    }

    @Test
    @DisplayName("提交的项目 ID 与有效项目数不一致（存在已删除/不存在项目）→ 400 语义")
    void register_invalidProjectIds() {
        RegisterRequest req = request("tester", "123456", "123456", Arrays.asList("p1", "p2"));
        when(projectService.listActiveByIds(Arrays.asList("p1", "p2")))
                .thenReturn(Collections.singletonList(project("p1", "项目一")));

        assertThatThrownBy(() -> registrationService.register(req))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("所属项目不存在或已删除");

        verify(userService, never()).registerUser(any(), anyString(), anyList());
    }

    @Test
    @DisplayName("注册成功 → general/启用、显示名=用户名，项目 ID 去重后分配")
    void register_success() {
        RegisterRequest req = request("  tester01  ", "123456", "123456", Arrays.asList(" p1 ", "p2", "p1"));
        when(projectService.listActiveByIds(Arrays.asList("p1", "p2")))
                .thenReturn(Arrays.asList(project("p1", "项目一"), project("p2", "项目二")));

        User created = registrationService.register(req);

        ArgumentCaptor<User> userCaptor = ArgumentCaptor.forClass(User.class);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<String>> idsCaptor = ArgumentCaptor.forClass(List.class);
        verify(userService).registerUser(userCaptor.capture(), anyString(), idsCaptor.capture());

        User saved = userCaptor.getValue();
        assertThat(saved.getUsername()).isEqualTo("tester01");
        assertThat(saved.getDisplayName()).isEqualTo("tester01");
        assertThat(saved.getRole()).isEqualTo("general");
        assertThat(saved.getStatus()).isEqualTo(1);
        assertThat(idsCaptor.getValue()).containsExactly("p1", "p2");
        assertThat(created).isSameAs(saved);
    }

    @Test
    @DisplayName("normalizeProjectIds：去 null/空白/重复，保持顺序")
    void normalizeProjectIds_dedupAndTrim() {
        assertThat(RegistrationService.normalizeProjectIds(Arrays.asList(" p2 ", null, "p1", "p2", "  ")))
                .containsExactly("p2", "p1");
        assertThat(RegistrationService.normalizeProjectIds(null)).isEmpty();
        assertThat(RegistrationService.normalizeProjectIds(Collections.emptyList())).isEmpty();
    }

    @Test
    @DisplayName("passwordsMatch：null 密码视为不一致，完全相等才通过")
    void passwordsMatch_edgeCases() {
        assertThat(RegistrationService.passwordsMatch("123456", "123456")).isTrue();
        assertThat(RegistrationService.passwordsMatch("123456", "1234567")).isFalse();
        assertThat(RegistrationService.passwordsMatch(null, null)).isFalse();
        assertThat(RegistrationService.passwordsMatch("123456", null)).isFalse();
    }
}
