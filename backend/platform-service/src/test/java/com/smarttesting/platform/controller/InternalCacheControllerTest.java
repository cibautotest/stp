package com.smarttesting.platform.controller;

import com.smarttesting.platform.entity.TestCase;
import com.smarttesting.platform.service.TestCaseService;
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
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 缓存回传接口单测：不带 cacheKey 走单列（现状）；带 cacheKey 写分片；401 / 404 / 413 / 非法 key 400。
 */
@ExtendWith(MockitoExtension.class)
class InternalCacheControllerTest {

    @Mock
    private TestCaseService testCaseService;

    @InjectMocks
    private InternalCacheController controller;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(controller, "uploadToken", "secret");
        ReflectionTestUtils.setField(controller, "maxUploadSize", 1024L);
    }

    private static TestCase existing() {
        TestCase tc = new TestCase();
        tc.setId("c1");
        tc.setCacheContent("OLD");
        return tc;
    }

    @Test
    @DisplayName("不带 cacheKey：覆盖用例单一缓存字段（现状行为）")
    void legacyUpload() {
        TestCase tc = existing();
        when(testCaseService.getById("c1")).thenReturn(tc);
        ResponseEntity<?> resp = controller.upload("c1", "secret", null, "NEW".getBytes(StandardCharsets.UTF_8));
        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(tc.getCacheContent()).isEqualTo("NEW");
        verify(testCaseService).updateById(tc);
        verify(testCaseService, never()).upsertShardedCache(anyString(), anyString(), anyString());
    }

    @Test
    @DisplayName("带 cacheKey：写入 (caseId, cacheKey) 分片，单一缓存不变")
    void shardedUpload() {
        TestCase tc = existing();
        when(testCaseService.getById("c1")).thenReturn(tc);
        ResponseEntity<?> resp = controller.upload("c1", "secret", "env_e1", "SHARD".getBytes(StandardCharsets.UTF_8));
        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
        verify(testCaseService).upsertShardedCache("c1", "env_e1", "SHARD");
        verify(testCaseService, never()).updateById(tc);
        assertThat(tc.getCacheContent()).isEqualTo("OLD");
    }

    @Test
    @DisplayName("token 错误 401 / 用例不存在 404 / 超限 413 / 非法 key 400")
    void errorCases() {
        byte[] body = "X".getBytes(StandardCharsets.UTF_8);
        when(testCaseService.getById("c9")).thenReturn(null);
        assertThat(controller.upload("c1", "wrong", null, body).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(controller.upload("c1", "secret", "bad key!", body).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(controller.upload("c9", "secret", null, body).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(controller.upload("c1", "secret", null, new byte[2048]).getStatusCode()).isEqualTo(HttpStatus.PAYLOAD_TOO_LARGE);
        verify(testCaseService, never()).updateById(any());
        verify(testCaseService, never()).upsertShardedCache(anyString(), anyString(), anyString());
    }
}
