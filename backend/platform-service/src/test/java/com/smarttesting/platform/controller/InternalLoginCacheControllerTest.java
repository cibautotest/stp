package com.smarttesting.platform.controller;

import com.smarttesting.platform.entity.LoginMethod;
import com.smarttesting.platform.service.LoginMethodService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 登录缓存回传接口单测：200 写入 / token 错误 401 / 登录方式不存在 404 / 超限 413 / 非法 ID 400。
 */
@ExtendWith(MockitoExtension.class)
class InternalLoginCacheControllerTest {

    @Mock
    private LoginMethodService loginMethodService;

    @InjectMocks
    private InternalLoginCacheController controller;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(controller, "uploadToken", "secret");
        ReflectionTestUtils.setField(controller, "maxUploadSize", 1024L);
    }

    @Test
    @DisplayName("正常回传：覆盖登录方式的缓存内容，返回 success")
    void uploadOverwritesCacheContent() {
        when(loginMethodService.getById("m1")).thenReturn(new LoginMethod());
        ResponseEntity<?> resp = controller.upload("m1", "secret", "CACHE".getBytes(StandardCharsets.UTF_8));
        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(resp.getBody()).isEqualTo(java.util.Map.of("success", true));
        verify(loginMethodService).updateCacheContent("m1", "CACHE");
    }

    @Test
    @DisplayName("token 错误 401，不写入")
    void wrongToken() {
        ResponseEntity<?> resp = controller.upload("m1", "bad", "CACHE".getBytes(StandardCharsets.UTF_8));
        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        verify(loginMethodService, never()).updateCacheContent(any(), any());
    }

    @Test
    @DisplayName("登录方式不存在 404，不写入")
    void loginMethodNotFound() {
        when(loginMethodService.getById("missing")).thenReturn(null);
        ResponseEntity<?> resp = controller.upload("missing", "secret", "CACHE".getBytes(StandardCharsets.UTF_8));
        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        verify(loginMethodService, never()).updateCacheContent(any(), any());
    }

    @Test
    @DisplayName("内容超过上限 413，不写入")
    void tooLarge() {
        byte[] big = new byte[1025];
        ResponseEntity<?> resp = controller.upload("m1", "secret", big);
        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.PAYLOAD_TOO_LARGE);
        verify(loginMethodService, never()).updateCacheContent(any(), any());
        verify(loginMethodService, never()).getById(any());
    }

    @Test
    @DisplayName("登录方式 ID 含非法字符 400")
    void invalidId() {
        ResponseEntity<?> resp = controller.upload("m/1", "secret", "CACHE".getBytes(StandardCharsets.UTF_8));
        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        verify(loginMethodService, never()).updateCacheContent(any(), any());
    }
}
