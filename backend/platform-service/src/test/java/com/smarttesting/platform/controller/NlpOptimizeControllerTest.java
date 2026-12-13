package com.smarttesting.platform.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smarttesting.platform.entity.NlpOptimizeRecord;
import com.smarttesting.platform.model.NlpOptimizeAdoptionRequest;
import com.smarttesting.platform.model.NlpOptimizeRequest;
import com.smarttesting.platform.model.NlpOptimizeResult;
import com.smarttesting.platform.service.NlpOptimizeService;
import com.smarttesting.platform.service.NlpOptimizeStatsService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * NLP 优化接口的薄层单测（Service Mock）：200 / 400 / 503 的映射，以及参数透传。
 */
@ExtendWith(MockitoExtension.class)
class NlpOptimizeControllerTest {

    @Mock
    private NlpOptimizeService nlpOptimizeService;

    @Mock
    private NlpOptimizeStatsService nlpOptimizeStatsService;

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
        when(nlpOptimizeService.optimize("打开首页，点击登录", "p1", "e1", "full", null)).thenReturn(result);

        ResponseEntity<?> resp = controller.optimize(null, request("full"));

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(resp.getBody()).isSameAs(result);
    }

    @Test
    @DisplayName("模式缺省 → 原样传 null，由服务按 full 处理")
    void defaultModePassedThrough() {
        when(nlpOptimizeService.optimize(eq("打开首页，点击登录"), eq("p1"), isNull(), isNull(), isNull())).thenReturn(new NlpOptimizeResult());
        NlpOptimizeRequest req = request(null);
        req.setEnvironmentId(null);

        ResponseEntity<?> resp = controller.optimize(null, req);

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
        verify(nlpOptimizeService).optimize("打开首页，点击登录", "p1", null, null, null);
    }

    @Test
    @DisplayName("formFill 步骤的接口 JSON 带结构化 actions（供气泡 / 插件直接使用）")
    void formFillActionsSerialized() throws Exception {
        NlpOptimizeResult result = new NlpOptimizeResult();
        NlpOptimizeResult.Step step = new NlpOptimizeResult.Step();
        step.setOperationMethod("formFill");
        step.setOperationType("form");
        NlpOptimizeResult.FormFillAction action = new NlpOptimizeResult.FormFillAction();
        action.setType("input");
        action.setField("姓名");
        action.setValue("张三");
        step.getActions().add(action);
        result.getSteps().add(step);
        when(nlpOptimizeService.optimize("打开首页，点击登录", "p1", "e1", "full", null)).thenReturn(result);

        String json = new ObjectMapper().writeValueAsString(controller.optimize(null, request("full")).getBody());

        assertThat(json)
                .contains("\"operationMethod\":\"formFill\"")
                .contains("\"actions\":[{\"type\":\"input\",\"field\":\"姓名\",\"value\":\"张三\"}]");
    }

    @Test
    @DisplayName("200：优化成功后登记记录并把 optimizeId 返回给前端")
    void recordsShownOptimization() {
        NlpOptimizeResult result = new NlpOptimizeResult();
        when(nlpOptimizeService.optimize(eq("打开首页，点击登录"), eq("p1"), eq("e1"), eq("full"), isNull())).thenReturn(result);
        when(nlpOptimizeStatsService.recordShown(eq(result), eq("create"), eq("7"), eq("p1"), anyLong())).thenReturn("opt-1");
        NlpOptimizeRequest req = request("full");
        req.setSource("create");
        Authentication auth = mock(Authentication.class);
        when(auth.getPrincipal()).thenReturn(7L);

        ResponseEntity<?> resp = controller.optimize(auth, req);

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(result.getOptimizeId()).isEqualTo("opt-1");
    }

    @Test
    @DisplayName("采纳上报：400 当 action=apply 但没有 finalNlp；400 当记录不存在")
    void adoptionBadInput() {
        NlpOptimizeAdoptionRequest req = new NlpOptimizeAdoptionRequest();
        req.setAction("apply");
        assertThat(controller.reportAdoption("opt-1", null, req).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);

        req.setFinalNlp("点击登录");
        when(nlpOptimizeStatsService.reportAdoption("gone", "apply", null, "点击登录", null))
                .thenThrow(new IllegalArgumentException("优化记录不存在: gone"));
        assertThat(controller.reportAdoption("gone", null, req).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    @DisplayName("采纳上报：带上当前用户 id，由服务校验记录归属")
    void adoptionCarriesCurrentUser() {
        NlpOptimizeAdoptionRequest req = new NlpOptimizeAdoptionRequest();
        req.setAction("discard");
        NlpOptimizeRecord record = new NlpOptimizeRecord();
        record.setStatus("discarded");
        Authentication auth = mock(Authentication.class);
        when(auth.getPrincipal()).thenReturn(7L);
        when(nlpOptimizeStatsService.reportAdoption("opt-1", "discard", null, null, "7")).thenReturn(record);

        ResponseEntity<?> resp = controller.reportAdoption("opt-1", auth, req);

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
        verify(nlpOptimizeStatsService).reportAdoption("opt-1", "discard", null, null, "7");
    }

    @Test
    @DisplayName("400：参数非法（IllegalArgumentException）")
    void badRequest() {
        when(nlpOptimizeService.optimize(eq("打开首页，点击登录"), eq("p1"), eq("e9"), eq("full"), isNull()))
                .thenThrow(new IllegalArgumentException("环境不存在或不属于该项目: e9"));

        NlpOptimizeRequest req = request("full");
        req.setEnvironmentId("e9");
        ResponseEntity<?> resp = controller.optimize(null, req);

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(((Map<?, ?>) resp.getBody()).get("error")).asString().contains("不属于该项目");
    }

    @Test
    @DisplayName("503：AI 不可用或输出不可解析，不返回未优化内容")
    void unavailable() {
        when(nlpOptimizeService.optimize(eq("打开首页，点击登录"), eq("p1"), eq("e1"), eq("rewrite"), isNull()))
                .thenThrow(new IllegalStateException("AI 优化失败: AI configuration is unavailable"));

        ResponseEntity<?> resp = controller.optimize(null, request("rewrite"));

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(((Map<?, ?>) resp.getBody()).get("error")).asString().contains("AI");
    }
}
