package com.smarttesting.platform.controller;

import com.smarttesting.platform.model.NlpOptimizeRequest;
import com.smarttesting.platform.model.NlpOptimizeResult;
import com.smarttesting.platform.service.NlpOptimizeService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * NLP 优化接口的薄层单测（Service Mock）：200 / 400 / 503 的映射，以及参数透传。
 */
@ExtendWith(MockitoExtension.class)
class NlpOptimizeControllerTest {

    @Mock
    private NlpOptimizeService nlpOptimizeService;

    @InjectMocks
    private NlpOptimizeController controller;

    private static NlpOptimizeRequest request(String mode) {
        NlpOptimizeRequest r = new NlpOptimizeRequest();
        r.setNlp("打开首页，点击登录");
        r.setProjectId("p1");
        r.setEnvironmentId("e1");
        r.setMode(mode);
        return r;
    }

    @Test
    @DisplayName("200：透传 nlp / 项目 / 环境 / 模式并返回结果")
    void ok() {
        NlpOptimizeResult result = new NlpOptimizeResult();
        result.setMode("full");
        when(nlpOptimizeService.optimize("打开首页，点击登录", "p1", "e1", "full")).thenReturn(result);

        ResponseEntity<?> resp = controller.optimize(request("full"));

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(resp.getBody()).isSameAs(result);
    }

    @Test
    @DisplayName("模式缺省 → 原样传 null，由服务按 full 处理")
    void defaultModePassedThrough() {
        when(nlpOptimizeService.optimize(eq("打开首页，点击登录"), eq("p1"), isNull(), isNull())).thenReturn(new NlpOptimizeResult());
        NlpOptimizeRequest req = request(null);
        req.setEnvironmentId(null);

        ResponseEntity<?> resp = controller.optimize(req);

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
        verify(nlpOptimizeService).optimize("打开首页，点击登录", "p1", null, null);
    }

    @Test
    @DisplayName("400：参数非法（IllegalArgumentException）")
    void badRequest() {
        when(nlpOptimizeService.optimize(eq("打开首页，点击登录"), eq("p1"), eq("e9"), eq("full")))
                .thenThrow(new IllegalArgumentException("环境不存在或不属于该项目: e9"));

        NlpOptimizeRequest req = request("full");
        req.setEnvironmentId("e9");
        ResponseEntity<?> resp = controller.optimize(req);

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(((Map<?, ?>) resp.getBody()).get("error")).asString().contains("不属于该项目");
    }

    @Test
    @DisplayName("503：AI 不可用或输出不可解析，不返回未优化内容")
    void unavailable() {
        when(nlpOptimizeService.optimize(eq("打开首页，点击登录"), eq("p1"), eq("e1"), eq("rewrite")))
                .thenThrow(new IllegalStateException("AI 优化失败: AI configuration is unavailable"));

        ResponseEntity<?> resp = controller.optimize(request("rewrite"));

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(((Map<?, ?>) resp.getBody()).get("error")).asString().contains("AI");
    }
}
