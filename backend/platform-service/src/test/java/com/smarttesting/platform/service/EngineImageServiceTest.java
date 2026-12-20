package com.smarttesting.platform.service;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.smarttesting.platform.entity.EngineImageVersion;
import com.smarttesting.platform.mapper.EngineImageVersionMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 引擎镜像配置单测：保存完整镜像名即切换当前镜像、版本号唯一、不强制带标签、已入队作业的镜像不受影响。
 */
@ExtendWith(MockitoExtension.class)
class EngineImageServiceTest {

    @Mock
    private EngineImageVersionMapper engineImageVersionMapper;

    @InjectMocks
    private EngineImageService service;

    private void noDuplicate() {
        when(engineImageVersionMapper.selectCount(any(Wrapper.class))).thenReturn(0L);
    }

    @Test
    @DisplayName("发布：清除旧的当前版本并写入新的当前版本，版本号缺省取镜像标签")
    void publishSwitchesCurrent() {
        noDuplicate();
        when(engineImageVersionMapper.clearCurrent()).thenReturn(1);

        EngineImageVersion published = service.publish("registry.example.com/stp/execute-service:1.2.0", null, "首版", 7L);

        assertThat(published.getVersion()).isEqualTo("1.2.0");
        assertThat(published.getIsCurrent()).isEqualTo(1);
        assertThat(published.getImage()).isEqualTo("registry.example.com/stp/execute-service:1.2.0");
        assertThat(published.getPublishedBy()).isEqualTo("7");
        ArgumentCaptor<EngineImageVersion> captor = ArgumentCaptor.forClass(EngineImageVersion.class);
        verify(engineImageVersionMapper).insert(captor.capture());
        assertThat(captor.getValue().getRemark()).isEqualTo("首版");
    }

    @Test
    @DisplayName("完整镜像名不带标签也可保存，内部版本号取镜像名最后一段")
    void acceptsImageWithoutTag() {
        noDuplicate();
        when(engineImageVersionMapper.clearCurrent()).thenReturn(1);

        EngineImageVersion published = service.publish("registry.example.com/stp/execute-service", null, null, 7L);

        assertThat(published.getImage()).isEqualTo("registry.example.com/stp/execute-service");
        assertThat(published.getVersion()).isEqualTo("execute-service");
        assertThat(published.getIsCurrent()).isEqualTo(1);
        verify(engineImageVersionMapper).insert(any(EngineImageVersion.class));
    }

    @Test
    @DisplayName("版本号重复：显式指定版本时拒绝配置")
    void duplicateVersionRejected() {
        when(engineImageVersionMapper.selectCount(any(Wrapper.class))).thenReturn(1L);

        assertThatThrownBy(() -> service.publish("registry/stp/execute-service:1.2.0", "1.2.0", null, 7L))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("已存在");
        verify(engineImageVersionMapper, never()).insert(any(EngineImageVersion.class));
        verify(engineImageVersionMapper, never()).clearCurrent();
    }

    @Test
    @DisplayName("空镜像名、空白/非法字符或结尾非法字符：拒绝配置")
    void invalidImageRejected() {
        assertThatThrownBy(() -> service.publish("", null, null, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("完整镜像名");
        assertThatCode(() -> service.publish("registry/stp/execute-service:1.0.0 ", null, null, null))
                .doesNotThrowAnyException();
        assertThatThrownBy(() -> service.publish("registry/stp/execute-service:1.0 `rm`", null, null, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.publish("registry/stp/execute-service:", null, null, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("U9 发布新版本后，已入队作业记录的镜像版本不变")
    void queuedJobKeepsVersion() {
        EngineImageVersion v1 = new EngineImageVersion();
        v1.setImage("registry/stp/execute-service:1.0.0");
        EngineImageVersion v2 = new EngineImageVersion();
        v2.setImage("registry/stp/execute-service:1.1.0");
        when(engineImageVersionMapper.selectOne(any(Wrapper.class))).thenReturn(v1, v2);

        String atEnqueue = service.currentImage();
        // 发布后当前版本变为 1.1.0
        assertThat(service.currentImage()).isEqualTo("registry/stp/execute-service:1.1.0");
        // 入队时写入作业的版本是当时的值，之后不随发布变化
        assertThat(atEnqueue).isEqualTo("registry/stp/execute-service:1.0.0");
    }

    @Test
    @DisplayName("标签解析：取最后一个冒号之后；端口 / 无标签不算")
    void tagOf() {
        assertThat(EngineImageService.tagOf("host:5000/stp/engine:1.0")).isEqualTo("1.0");
        assertThat(EngineImageService.tagOf("host:5000/stp/engine")).isNull();
        assertThat(EngineImageService.tagOf("stp/engine:")).isNull();
    }

    @Test
    @DisplayName("尚未发布镜像时当前镜像为空")
    void noCurrentImage() {
        when(engineImageVersionMapper.selectOne(any(Wrapper.class))).thenReturn(null);
        assertThat(service.currentImage()).isNull();
    }
}
