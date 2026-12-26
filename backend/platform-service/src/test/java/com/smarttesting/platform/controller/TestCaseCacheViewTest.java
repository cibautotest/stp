package com.smarttesting.platform.controller;

import com.smarttesting.platform.entity.CaseCache;
import com.smarttesting.platform.entity.TestCase;
import com.smarttesting.platform.service.NlpStandardizationService;
import com.smarttesting.platform.service.TestCaseService;
import com.smarttesting.platform.service.YamlGeneratorService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** GET /cases/{id}/caches：单一缓存 + 分片列表；用例不存在 404 */
@ExtendWith(MockitoExtension.class)
class TestCaseCacheViewTest {

    @Mock private TestCaseService testCaseService;
    @Mock private YamlGeneratorService yamlGeneratorService;
    @Mock private NlpStandardizationService nlpStandardizationService;

    @InjectMocks
    private TestCaseController controller;

    @Test
    @DisplayName("返回单一缓存与按分片的缓存列表")
    void listWithShards() {
        TestCase tc = new TestCase();
        tc.setId("c1");
        tc.setCacheContent("LEGACY");
        CaseCache shard = new CaseCache();
        shard.setCaseId("c1");
        shard.setCacheKey("env_e1");
        shard.setContent("SHARD");
        when(testCaseService.getById("c1")).thenReturn(tc);
        when(testCaseService.listShardedCaches("c1")).thenReturn(List.of(shard));

        ResponseEntity<?> resp = controller.getCaches("c1");

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
        @SuppressWarnings("unchecked")
        Map<String, Object> body = (Map<String, Object>) resp.getBody();
        assertThat(body).containsEntry("cacheContent", "LEGACY");
        assertThat(body.get("shards").toString()).contains("env_e1").contains("SHARD");
    }

    @Test
    @DisplayName("用例不存在 → 404")
    void notFound() {
        when(testCaseService.getById("c9")).thenReturn(null);
        assertThat(controller.getCaches("c9").getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    @DisplayName("删除单个分片缓存")
    void deleteShard() {
        TestCase tc = new TestCase();
        tc.setId("c1");
        when(testCaseService.getById("c1")).thenReturn(tc);

        ResponseEntity<?> resp = controller.deleteCacheShard("c1", "env_e1");

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
        verify(testCaseService).deleteShardedCache("c1", "env_e1");
    }

    @Test
    @DisplayName("非法分片 key → 400，不删除")
    void deleteShardInvalidKey() {
        TestCase tc = new TestCase();
        tc.setId("c1");
        when(testCaseService.getById("c1")).thenReturn(tc);

        ResponseEntity<?> resp = controller.deleteCacheShard("c1", "env.bad/key");

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        verify(testCaseService, never()).deleteShardedCache("c1", "env.bad/key");
    }

    @Test
    @DisplayName("删除单一基础缓存")
    void deleteLegacyCache() {
        TestCase tc = new TestCase();
        tc.setId("c1");
        when(testCaseService.getById("c1")).thenReturn(tc);

        ResponseEntity<?> resp = controller.deleteCache("c1");

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
        verify(testCaseService).clearSingleCache("c1");
    }

    @Test
    @DisplayName("删除全部缓存（基础 + 分片）")
    void deleteAllCaches() {
        TestCase tc = new TestCase();
        tc.setId("c1");
        when(testCaseService.getById("c1")).thenReturn(tc);

        ResponseEntity<?> resp = controller.deleteAllCaches("c1");

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
        verify(testCaseService).clearAllCaches("c1");
    }

    @Test
    @DisplayName("删除缓存：用例不存在 → 404")
    void deleteCacheNotFound() {
        when(testCaseService.getById("c9")).thenReturn(null);
        assertThat(controller.deleteCache("c9").getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(controller.deleteCacheShard("c9", "env_e1").getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(controller.deleteAllCaches("c9").getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }
}
