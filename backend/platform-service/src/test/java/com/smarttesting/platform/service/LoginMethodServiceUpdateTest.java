package com.smarttesting.platform.service;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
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

        // 用户名从空改为 u2 属于登录内容变更：走"重置缓存状态并清空缓存内容"的更新语句，projectId 同样沿用原值
        ArgumentCaptor<LoginMethod> captor = ArgumentCaptor.forClass(LoginMethod.class);
        verify(loginMethodMapper).update(captor.capture(), any());
        assertThat(captor.getValue().getProjectId()).isEqualTo("p1");
        assertThat(captor.getValue().getCacheStatus()).isEqualTo("uncached");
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

    private static LoginMethod storedWithCache() {
        LoginMethod existing = new LoginMethod();
        existing.setId("m1");
        existing.setProjectId("p1");
        existing.setType("local");
        existing.setLoginUrl("https://sso.example.com/login");
        existing.setUsername("u1");
        existing.setPassword("old-pw");
        existing.setCacheStatus("cached");
        existing.setCacheContent("cache: yaml");
        return existing;
    }

    @Test
    @DisplayName("修改密码后：状态重置为 uncached，并用显式置空的更新语句清掉缓存内容")
    void passwordChangeClearsCacheContent() {
        when(loginMethodMapper.selectById("m1")).thenReturn(storedWithCache());
        LoginMethod patch = new LoginMethod();
        patch.setId("m1");
        patch.setPassword("new-pw");

        loginMethodService.updateMethod(patch);

        ArgumentCaptor<LoginMethod> captor = ArgumentCaptor.forClass(LoginMethod.class);
        verify(loginMethodMapper).update(captor.capture(), any());
        assertThat(captor.getValue().getCacheStatus()).isEqualTo("uncached");
        assertThat(captor.getValue().getPassword()).isEqualTo("new-pw");
        verify(loginMethodMapper, never()).updateById(any());
    }

    @Test
    @DisplayName("回传缓存内容：用显式 set cache_content 的更新语句覆盖写入")
    void updateCacheContentSetsColumn() {
        loginMethodService.updateCacheContent("m1", "cache: yaml");

        ArgumentCaptor<Wrapper<LoginMethod>> captor = ArgumentCaptor.forClass(Wrapper.class);
        verify(loginMethodMapper).update(isNull(), captor.capture());
        assertThat(captor.getValue().getSqlSet()).contains("cache_content");
    }

    @Test
    @DisplayName("只改名称：缓存状态与缓存内容都保持不变，仍按主键更新")
    void renameKeepsCache() {
        when(loginMethodMapper.selectById("m1")).thenReturn(storedWithCache());
        LoginMethod patch = new LoginMethod();
        patch.setId("m1");
        patch.setName("新名称");

        loginMethodService.updateMethod(patch);

        ArgumentCaptor<LoginMethod> captor = ArgumentCaptor.forClass(LoginMethod.class);
        verify(loginMethodMapper).updateById(captor.capture());
        assertThat(captor.getValue().getCacheStatus()).isNull();
        verify(loginMethodMapper, never()).update(any(), any());
    }

    @Test
    @DisplayName("创建与更新请求里携带的 cacheContent 一律被忽略")
    void clientCacheContentIgnored() {
        LoginMethod created = new LoginMethod();
        created.setProjectId("p1");
        created.setType("local");
        created.setCacheContent("forged");
        loginMethodService.createMethod(created);
        ArgumentCaptor<LoginMethod> createdCaptor = ArgumentCaptor.forClass(LoginMethod.class);
        verify(loginMethodMapper).insert(createdCaptor.capture());
        assertThat(createdCaptor.getValue().getCacheContent()).isNull();

        when(loginMethodMapper.selectById("m1")).thenReturn(storedWithCache());
        LoginMethod patch = new LoginMethod();
        patch.setId("m1");
        patch.setName("新名称");
        patch.setCacheContent("forged");
        loginMethodService.updateMethod(patch);
        ArgumentCaptor<LoginMethod> updatedCaptor = ArgumentCaptor.forClass(LoginMethod.class);
        verify(loginMethodMapper).updateById(updatedCaptor.capture());
        assertThat(updatedCaptor.getValue().getCacheContent()).isNull();
    }
}
