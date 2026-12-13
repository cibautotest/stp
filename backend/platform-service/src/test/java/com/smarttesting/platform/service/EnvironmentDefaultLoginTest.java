package com.smarttesting.platform.service;

import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.smarttesting.platform.entity.Environment;
import com.smarttesting.platform.entity.LoginMethod;
import com.smarttesting.platform.mapper.EnvironmentMapper;
import com.smarttesting.platform.mapper.LoginMethodMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 环境默认登录账户（environment-default-login）单测：Mapper 全部 Mock，不连库。
 * 覆盖：保存校验（同项目）、更新语义（null 不改 / 空串清除 / 非法拒绝）、
 * 执行解析顺序（用例直绑 > 环境默认 > 无）、删除账户时的引用清理。
 */
@ExtendWith(MockitoExtension.class)
class EnvironmentDefaultLoginTest {

    @Mock
    private EnvironmentMapper environmentMapper;

    @Mock
    private LoginMethodMapper loginMethodMapper;

    @InjectMocks
    private EnvironmentService environmentService;

    @BeforeEach
    void injectBaseMapper() {
        // ServiceImpl.baseMapper 类型为 BaseMapper，Mockito 无法按名消歧，显式注入
        ReflectionTestUtils.setField(environmentService, "baseMapper", environmentMapper);
    }

    private static LoginMethod login(String id, String projectId) {
        LoginMethod lm = new LoginMethod();
        lm.setId(id);
        lm.setProjectId(projectId);
        lm.setType("local");
        return lm;
    }

    private static Environment request(String defaultLoginMethodId) {
        Environment e = new Environment();
        e.setProjectId("p1");
        e.setName("SIT");
        e.setBaseUrl("https://sit.example.com");
        e.setDefaultLoginMethodId(defaultLoginMethodId);
        return e;
    }

    private static Environment existing(String id, String defaultLoginMethodId) {
        Environment e = request(defaultLoginMethodId);
        e.setId(id);
        return e;
    }

    @Nested
    @DisplayName("创建环境")
    class Create {

        @Test
        @DisplayName("默认账户属于本项目 → 去空格后保存")
        void valid() {
            when(loginMethodMapper.selectById("lm-1")).thenReturn(login("lm-1", "p1"));

            environmentService.createEnvironment(request(" lm-1 "));

            ArgumentCaptor<Environment> captor = ArgumentCaptor.forClass(Environment.class);
            verify(environmentMapper).insert(captor.capture());
            assertThat(captor.getValue().getDefaultLoginMethodId()).isEqualTo("lm-1");
        }

        @Test
        @DisplayName("默认账户属于其他项目 → 400，不落库")
        void otherProject() {
            when(loginMethodMapper.selectById("lm-2")).thenReturn(login("lm-2", "p2"));

            assertThatThrownBy(() -> environmentService.createEnvironment(request("lm-2")))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("不属于该项目");
            verify(environmentMapper, never()).insert(any(Environment.class));
        }

        @Test
        @DisplayName("默认账户不存在 → 400")
        void notFound() {
            when(loginMethodMapper.selectById("lm-x")).thenReturn(null);

            assertThatThrownBy(() -> environmentService.createEnvironment(request("lm-x")))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("登录账户不存在");
        }

        @Test
        @DisplayName("未指定默认账户 → 存 null，且不查询账户")
        void blank() {
            environmentService.createEnvironment(request("  "));

            ArgumentCaptor<Environment> captor = ArgumentCaptor.forClass(Environment.class);
            verify(environmentMapper).insert(captor.capture());
            assertThat(captor.getValue().getDefaultLoginMethodId()).isNull();
            verify(loginMethodMapper, never()).selectById(any());
        }
    }

    @Nested
    @DisplayName("更新环境")
    class Update {

        @Test
        @DisplayName("未携带字段（null）→ 保持原值")
        void nullKeeps() {
            when(environmentMapper.selectById("e1")).thenReturn(existing("e1", "lm-old"));

            Environment result = environmentService.updateEnvironment(existing("e1", null));

            assertThat(result.getDefaultLoginMethodId()).isEqualTo("lm-old");
        }

        @Test
        @DisplayName("传空串 → 清除默认账户")
        void emptyClears() {
            when(environmentMapper.selectById("e1")).thenReturn(existing("e1", "lm-old"));

            Environment result = environmentService.updateEnvironment(existing("e1", ""));

            assertThat(result.getDefaultLoginMethodId()).isNull();
            // updateById 忽略 null 字段，清除必须显式 set null 才能落库
            verify(environmentMapper).update(isNull(), any(UpdateWrapper.class));
        }

        @Test
        @DisplayName("传其他项目的账户 → 400，不更新")
        void invalid() {
            when(environmentMapper.selectById("e1")).thenReturn(existing("e1", "lm-old"));
            when(loginMethodMapper.selectById("lm-9")).thenReturn(login("lm-9", "p2"));

            assertThatThrownBy(() -> environmentService.updateEnvironment(existing("e1", "lm-9")))
                    .isInstanceOf(IllegalArgumentException.class);
            verify(environmentMapper, never()).updateById(any(Environment.class));
        }
    }

    @Nested
    @DisplayName("执行解析顺序")
    class Resolve {

        @Test
        @DisplayName("用例直绑账户 → 直接返回，不查环境")
        void caseBoundFirst() {
            assertThat(environmentService.resolveCaseLoginMethodId("lm-case", "env-1")).isEqualTo("lm-case");
            verify(environmentMapper, never()).selectById(any());
        }

        @Test
        @DisplayName("未直绑、环境有默认账户 → 返回环境默认账户")
        void envDefault() {
            when(environmentMapper.selectById("env-1")).thenReturn(existing("env-1", "lm-env"));

            assertThat(environmentService.resolveCaseLoginMethodId(null, "env-1")).isEqualTo("lm-env");
        }

        @Test
        @DisplayName("未直绑、环境无默认账户 → null")
        void envWithoutDefault() {
            when(environmentMapper.selectById("env-1")).thenReturn(existing("env-1", null));

            assertThat(environmentService.resolveCaseLoginMethodId(null, "env-1")).isNull();
        }

        @Test
        @DisplayName("未直绑、未选环境或环境已删除 → null（不阻断执行）")
        void noEnvOrMissingEnv() {
            assertThat(environmentService.resolveCaseLoginMethodId(null, null)).isNull();
            when(environmentMapper.selectById("env-gone")).thenReturn(null);
            assertThat(environmentService.resolveCaseLoginMethodId(null, "env-gone")).isNull();
        }
    }

    @Test
    @DisplayName("删除登录账户 → 清空环境上的默认账户引用")
    void clearDefaultLogin() {
        environmentService.clearDefaultLogin("lm-1");

        verify(environmentMapper).update(isNull(), any(UpdateWrapper.class));
    }
}
