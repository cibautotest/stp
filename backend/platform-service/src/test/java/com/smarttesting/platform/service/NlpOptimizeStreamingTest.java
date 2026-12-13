package com.smarttesting.platform.service;

import com.smarttesting.platform.entity.Environment;
import com.smarttesting.platform.model.NlpOptimizeResult;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 流式优化（nlp-optimize-workbench）单测：事件顺序、右栏保持原值（不自动参数化）、
 * 参数候选对优化后文本重新扫描、失败不伪装成功。
 */
@ExtendWith(MockitoExtension.class)
class NlpOptimizeStreamingTest {

    @Mock
    private ParameterizationAiClient aiClient;

    @Mock
    private EnvironmentService environmentService;

    @Mock
    private NlpParameterizationService parameterizationService;

    @InjectMocks
    private NlpOptimizeService service;

    /** 记录事件名（不关心负载，负载结构另有断言） */
    private static final class RecordingSink implements NlpOptimizeService.StreamSink {
        final List<String> names = new ArrayList<>();

        @Override
        public void event(String name, Object data) {
            names.add(name);
        }
    }

    private static String stepJson(int source, String instruction) {
        return "{\"sourceIndex\":" + source + ",\"operationMethod\":\"aiInput\",\"operationType\":\"input\",\"target\":\"账号框\","
                + "\"instruction\":\"" + instruction + "\",\"dynamic\":false,\"informationSource\":\"explicit\","
                + "\"confidence\":95,\"issues\":[]}";
    }

    private static String aiJson(String... steps) {
        return "{\"steps\":[" + String.join(",", steps) + "],\"warnings\":[]}";
    }

    private static Environment envWithAccount() {
        Environment env = new Environment();
        env.setId("e1");
        env.setName("测试环境");
        env.setVariables("{\"客户.账号\":\"admin01\"}");
        return env;
    }

    private void streamReturns(String content, List<String> reasoningSeen) {
        doAnswer(invocation -> {
            Consumer<String> onReasoning = invocation.getArgument(2);
            Consumer<String> onContent = invocation.getArgument(3);
            onReasoning.accept("先看步骤");
            reasoningSeen.add("先看步骤");
            onContent.accept(content);
            return null;
        }).when(aiClient).stream(anyString(), anyString(), any(), any());
    }

    @Test
    @DisplayName("事件顺序：stage(exact) → stage(rewrite) → reasoning → steps → stage(parameterize) → parameterize")
    void emitsStagesInOrder() {
        when(environmentService.resolveEffective("p1", "e1")).thenReturn(envWithAccount());
        when(parameterizationService.localPropose(anyString(), ArgumentMatchers.<String, String>anyMap()))
                .thenReturn(new NlpParameterizationService.Proposal());
        List<String> reasoning = new ArrayList<>();
        streamReturns(aiJson(stepJson(1, "在账号框输入 admin01")), reasoning);

        RecordingSink sink = new RecordingSink();
        NlpOptimizeService.StreamResult out = service.optimizeStreaming("在账号框输入 admin01", "p1", "e1", "rewrite", sink);

        assertThat(sink.names).containsExactly(
                "stage", "stage", "reasoning", "steps", "stage", "parameterize");
        assertThat(out.getResult().getNlp()).contains("在账号框输入 admin01");
        assertThat(reasoning).containsExactly("先看步骤");
    }

    @Test
    @DisplayName("右栏保持原值：流式路径不自动把取值替换成变量")
    void doesNotAutoParameterize() {
        when(environmentService.resolveEffective("p1", "e1")).thenReturn(envWithAccount());
        when(parameterizationService.localPropose(anyString(), ArgumentMatchers.<String, String>anyMap()))
                .thenReturn(new NlpParameterizationService.Proposal());
        streamReturns(aiJson(stepJson(1, "在账号框输入 admin01")), new ArrayList<>());

        NlpOptimizeService.StreamResult out = service.optimizeStreaming("在账号框输入 admin01", "p1", "e1", "rewrite", new RecordingSink());

        assertThat(out.getResult().getNlp()).isEqualTo("在账号框输入 admin01");
        assertThat(out.getResult().getAppliedParameters()).isEmpty();
        assertThat(out.getResult().getGuessedParameters()).isEmpty();
        verify(parameterizationService, never()).apply(any(), any(), any());
    }

    @Test
    @DisplayName("参数候选扫描的是优化后的文本，不是原始 NLP")
    void proposalScansOptimizedText() {
        when(environmentService.resolveEffective("p1", "e1")).thenReturn(envWithAccount());
        when(parameterizationService.localPropose(anyString(), ArgumentMatchers.<String, String>anyMap()))
                .thenReturn(new NlpParameterizationService.Proposal());
        streamReturns(aiJson(stepJson(1, "在账号框输入 admin01"), stepJson(1, "点击登录按钮")), new ArrayList<>());

        service.optimizeStreaming("输入admin01后点击登录按钮", "p1", "e1", "rewrite", new RecordingSink());

        ArgumentCaptor<String> texts = ArgumentCaptor.forClass(String.class);
        verify(parameterizationService, org.mockito.Mockito.atLeastOnce())
                .localPropose(texts.capture(), ArgumentMatchers.<String, String>anyMap());
        // 第一次是原始文本的秒级预览，最后一次必须是优化后「一步一行」的文本
        assertThat(texts.getAllValues()).contains("在账号框输入 admin01\n点击登录按钮");
    }

    @Test
    @DisplayName("AI 失败抛 IllegalStateException，不返回未优化内容当成功")
    void aiFailurePropagates() {
        when(environmentService.resolveEffective(eq("p1"), eq("e1"))).thenReturn(envWithAccount());
        when(parameterizationService.localPropose(anyString(), ArgumentMatchers.<String, String>anyMap()))
                .thenReturn(new NlpParameterizationService.Proposal());
        doAnswer(invocation -> {
            throw new IllegalStateException("尚未配置 AI 模型");
        }).when(aiClient).stream(anyString(), anyString(), any(), any());

        assertThatThrownBy(() -> service.optimizeStreaming("点击登录", "p1", "e1", "rewrite", new RecordingSink()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("AI 优化失败");
    }

    @Test
    @DisplayName("localPropose 只做本地精确匹配：值命中即出候选，不依赖模型")
    void localProposeMatchesLiteralValues() {
        NlpParameterizationService real = new NlpParameterizationService();
        NlpParameterizationService.Proposal proposal = real.localPropose(
                "在账号框输入 admin01\n点击查询", Map.of("客户.账号", "admin01"));

        assertThat(proposal.getItems()).hasSize(1);
        assertThat(proposal.getItems().get(0).getText()).isEqualTo("admin01");
        assertThat(proposal.getItems().get(0).getVariable()).isEqualTo("客户.账号");
        assertThat(proposal.getItems().get(0).getOccurrences()).hasSize(1);
    }

    @Test
    @DisplayName("单行输入：模型把 sourceIndex 写成步骤序号（或不填）时仍按该行拆分，不回退原文")
    void singleLineInputToleratesStraySourceIndex() {
        when(aiClient.complete(anyString(), anyString(), org.mockito.ArgumentMatchers.anyInt()))
                .thenReturn("{\"steps\":[" + stepJson(1, "打开贷款申请页面")
                        + "," + stepJson(2, "在贷款申请页面主贷人姓名输入框中输入测试主贷甲")
                        + "," + stepJson(3, "点击贷款申请页面的查询按钮") + "],\"warnings\":[]}");

        NlpOptimizeResult result = service.optimize("打开贷款申请页面，输入主贷人姓名测试主贷甲，点击查询按钮", "p1", "e1", "rewrite");

        assertThat(result.getSteps()).hasSize(3);
        assertThat(result.getNlp()).isEqualTo("打开贷款申请页面\n在贷款申请页面主贷人姓名输入框中输入测试主贷甲\n点击贷款申请页面的查询按钮");
        assertThat(result.getSteps()).noneMatch(s -> "manual_review".equals(s.getStatus()));
    }

    @Test
    @DisplayName("单行输入：某一步是空指令时只丢那一步，其余拆分结果保留")
    void blankSubStepDoesNotKillSplit() {
        when(aiClient.complete(anyString(), anyString(), org.mockito.ArgumentMatchers.anyInt()))
                .thenReturn("{\"steps\":[" + stepJson(1, "打开贷款申请页面")
                        + "," + stepJson(1, "") + "],\"warnings\":[]}");

        NlpOptimizeResult result = service.optimize("打开贷款申请页面，输入账号", "p1", "e1", "rewrite");

        assertThat(result.getSteps()).hasSize(1);
        assertThat(result.getNlp()).isEqualTo("打开贷款申请页面");
    }

    @Test
    @DisplayName("多行输入：编号落不到任何原始行的步骤被丢弃，对应行回退原文")
    void multiLineDropsUnlocatableSteps() {
        when(aiClient.complete(anyString(), anyString(), org.mockito.ArgumentMatchers.anyInt()))
                .thenReturn("{\"steps\":[" + stepJson(1, "点击贷款申请页面的查询按钮")
                        + "," + stepJson(9, "验证列表中出现结果") + "],\"warnings\":[]}");

        NlpOptimizeResult result = service.optimize("点击查询\n验证列表中出现结果", "p1", "e1", "rewrite");

        assertThat(result.getSteps()).hasSize(2);
        assertThat(result.getSteps().get(0).getInstruction()).isEqualTo("点击贷款申请页面的查询按钮");
        assertThat(result.getSteps().get(1).getInstruction()).isEqualTo("验证列表中出现结果");
        assertThat(result.getSteps().get(1).getStatus()).isEqualTo(NlpOptimizeResult.STATUS_MANUAL_REVIEW);
    }

    @Test
    @DisplayName("同步 optimize 的 full 语义不变：仍然自动替换精确匹配（API 兼容）")
    void syncFullStillAutoApplies() {
        when(environmentService.resolveEffective("p1", "e1")).thenReturn(envWithAccount());
        when(aiClient.complete(anyString(), anyString(), org.mockito.ArgumentMatchers.anyInt()))
                .thenReturn(aiJson(stepJson(1, "在账号框输入 admin01")));
        NlpParameterizationService.Proposal proposal = new NlpParameterizationService.Proposal();
        NlpParameterizationService.Item exact = new NlpParameterizationService.Item();
        exact.setVariable("客户.账号");
        exact.setKind("exact");
        exact.setText("admin01");
        NlpParameterizationService.Occurrence occ = new NlpParameterizationService.Occurrence();
        occ.setIndex(0);
        occ.setLine(1);
        exact.setOccurrences(List.of(occ));
        proposal.setItems(List.of(exact));
        when(parameterizationService.propose(anyString(), org.mockito.ArgumentMatchers.<Map<String, String>>any()))
                .thenReturn(proposal);
        NlpParameterizationService.ApplyResult applied = new NlpParameterizationService.ApplyResult();
        applied.setNlp("在账号框输入 ${客户.账号}");
        when(parameterizationService.apply(any(), any(), any())).thenReturn(applied);

        NlpOptimizeResult result = service.optimize("在账号框输入 admin01", "p1", "e1", "full");

        assertThat(result.getNlp()).isEqualTo("在账号框输入 ${客户.账号}");
        assertThat(result.getAppliedParameters()).containsExactly("客户.账号");
    }
}
