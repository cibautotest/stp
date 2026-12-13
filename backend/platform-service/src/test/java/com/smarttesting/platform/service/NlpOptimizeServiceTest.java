package com.smarttesting.platform.service;

import com.smarttesting.platform.entity.Environment;
import com.smarttesting.platform.model.NlpOptimizeResult;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.groups.Tuple.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * NLP 优化服务（nlp-optimize-service）单测：AI 客户端 / 环境 / 参数化全部 Mock。
 * 覆盖：步骤拆分与占位符保留、占位符丢失回退、非法操作类型、动态标记由程序添加、
 * 动态/文件步骤不送 AI、待确认标记、full 模式只自动应用精确匹配、失败不降级。
 */
@ExtendWith(MockitoExtension.class)
class NlpOptimizeServiceTest {

    @Mock
    private ParameterizationAiClient aiClient;

    @Mock
    private EnvironmentService environmentService;

    @Mock
    private NlpParameterizationService parameterizationService;

    @InjectMocks
    private NlpOptimizeService service;

    /** 精确匹配出现位置（apply 用同一规则定位，这里只需要 index） */
    private static List<NlpParameterizationService.Occurrence> occ(int... indexes) {
        List<NlpParameterizationService.Occurrence> out = new ArrayList<>();
        for (int i : indexes) {
            NlpParameterizationService.Occurrence o = new NlpParameterizationService.Occurrence();
            o.setIndex(i);
            out.add(o);
        }
        return out;
    }

    private static String ai(String... steps) {
        return "{\"steps\":[" + String.join(",", steps) + "],\"warnings\":[]}";
    }

    private static String step(int source, String method, String instruction) {
        return "{\"sourceIndex\":" + source + ",\"operationMethod\":\"" + method + "\",\"instruction\":\""
                + instruction + "\",\"dynamic\":false,\"informationSource\":\"explicit\",\"confidence\":95,\"issues\":[]}";
    }

    @Nested
    @DisplayName("步骤优化（rewrite 模式）")
    class Rewrite {

        @Test
        @DisplayName("一个原始步骤可拆成多步；占位符原样保留；不调用参数化")
        void splitsStepsAndKeepsTokens() {
            String nlp = "打开首页并点击登录按钮\n输入 ${账号} 和密码 123456";
            when(aiClient.complete(anyString(), anyString(), anyInt())).thenReturn(ai(
                    step(1, "aiWaitFor", "等待首页加载完成"),
                    step(1, "aiTap", "点击首页右上角的登录按钮"),
                    step(2, "aiInput", "在登录页的账号输入框中输入 ${账号}"),
                    step(2, "aiInput", "在登录页的密码输入框中输入 123456")));

            NlpOptimizeResult r = service.optimize(nlp, "p1", null, "rewrite");

            assertThat(r.getMode()).isEqualTo("rewrite");
            assertThat(r.getNlp()).isEqualTo("等待首页加载完成\n点击首页右上角的登录按钮\n在登录页的账号输入框中输入 ${账号}\n在登录页的密码输入框中输入 123456");
            assertThat(r.getSteps()).hasSize(4);
            NlpOptimizeResult.Step account = r.getSteps().get(2);
            assertThat(account.getSourceIndex()).isEqualTo(2);
            assertThat(account.getSequence()).isEqualTo(3);
            assertThat(account.getStatus()).isEqualTo("optimized");
            assertThat(account.getParameters()).containsExactly("账号");
            // 模型产出的步骤才算进采纳率分母
            assertThat(account.isAiProduced()).isTrue();
            // 分段：普通文本 + 参数 Token，供前端做参数高亮
            assertThat(account.getSegments()).hasSize(2);
            assertThat(account.getSegments().get(1).getType()).isEqualTo("parameter");
            assertThat(account.getSegments().get(1).getName()).isEqualTo("账号");
            assertThat(r.getParameters()).containsExactly("账号");
            verifyNoInteractions(parameterizationService);
        }

        @Test
        @DisplayName("原始步骤文本进入 user prompt；rewrite 不要求模型做参数化")
        void promptCarriesOriginalSteps() {
            when(aiClient.complete(anyString(), anyString(), anyInt())).thenReturn(ai(step(1, "aiTap", "点击查询")));
            service.optimize("点击${客户.姓名}的详情", "p1", null, "rewrite");
            ArgumentCaptor<String> user = ArgumentCaptor.forClass(String.class);
            ArgumentCaptor<String> system = ArgumentCaptor.forClass(String.class);
            verify(aiClient).complete(system.capture(), user.capture(), eq(NlpOptimizeService.AI_TIMEOUT_MS));
            assertThat(user.getValue()).contains("点击${客户.姓名}的详情");
            assertThat(system.getValue()).contains("原样保留").contains("${");
            // 思考型模型非流式调用 30s 实测超时，必须使用放宽后的超时
            assertThat(NlpOptimizeService.AI_TIMEOUT_MS).isGreaterThan(30000);
        }

        @Test
        @DisplayName("占位符在优化中丢失 → 该原始步骤回退为原文并标记 manual_review，其余步骤保留")
        void tokenLossFallsBackToOriginalLine() {
            String nlp = "点击登录按钮\n输入 ${账号}";
            when(aiClient.complete(anyString(), anyString(), anyInt())).thenReturn(ai(
                    step(1, "aiTap", "点击登录按钮"),
                    step(2, "aiInput", "在账号框输入 admin")));

            NlpOptimizeResult r = service.optimize(nlp, "p1", null, "rewrite");

            assertThat(r.getSteps()).hasSize(2);
            NlpOptimizeResult.Step fallback = r.getSteps().get(1);
            assertThat(fallback.getInstruction()).isEqualTo("输入 ${账号}");
            assertThat(fallback.getStatus()).isEqualTo("manual_review");
            assertThat(fallback.getIssues()).anyMatch(s -> s.contains("占位符"));
            assertThat(r.getSteps().get(0).getStatus()).isEqualTo("optimized");
            assertThat(r.getSteps().get(0).isAiProduced()).isTrue();
            // 回退的是原文，不算 AI 产出
            assertThat(fallback.isAiProduced()).isFalse();
            assertThat(r.getNlp()).isEqualTo("点击登录按钮\n输入 ${账号}");
        }

        @Test
        @DisplayName("模型擅自新增原文没有的占位符 → 同样回退原文")
        void injectedTokenFallsBack() {
            when(aiClient.complete(anyString(), anyString(), anyInt())).thenReturn(ai(step(1, "aiInput", "输入 ${隐藏参数}")));
            NlpOptimizeResult r = service.optimize("输入账号", "p1", null, "rewrite");
            assertThat(r.getSteps().get(0).getInstruction()).isEqualTo("输入账号");
            assertThat(r.getSteps().get(0).getStatus()).isEqualTo("manual_review");
        }

        @Test
        @DisplayName("操作类型不在支持范围 → 回退为 aiAct 并标记 needs_confirmation")
        void unknownMethodFlagged() {
            when(aiClient.complete(anyString(), anyString(), anyInt())).thenReturn(ai(step(1, "swipeLeft", "向左滑动列表")));
            NlpOptimizeResult.Step s = service.optimize("向左滑动列表", "p1", null, "rewrite").getSteps().get(0);
            assertThat(s.getOperationMethod()).isEqualTo("aiAct");
            assertThat(s.getStatus()).isEqualTo("needs_confirmation");
            assertThat(s.getIssues()).anyMatch(x -> x.contains("操作类型"));
        }

        @Test
        @DisplayName("动态内容由程序加【动态】前缀，不依赖模型输出标记")
        void dynamicMarkAddedByProgram() {
            when(aiClient.complete(anyString(), anyString(), anyInt())).thenReturn(
                    "{\"steps\":[{\"sourceIndex\":1,\"operationMethod\":\"aiInput\",\"instruction\":\"输入短信验证码 123456\",\"dynamic\":true,\"informationSource\":\"explicit\",\"confidence\":95,\"issues\":[]}]}");
            NlpOptimizeResult.Step s = service.optimize("输入短信验证码 123456", "p1", null, "rewrite").getSteps().get(0);
            assertThat(s.isDynamic()).isTrue();
            assertThat(s.getInstruction()).startsWith("【动态】").contains("123456");
        }

        @Test
        @DisplayName("已是【动态】或文件步骤的行不送 AI，原样透传")
        void passthroughLinesSkipAi() {
            String nlp = "【动态】 输入验证码 1234\n上传文件 C:/a.pdf 到附件控件\n点击查询";
            when(aiClient.complete(anyString(), anyString(), anyInt())).thenReturn(ai(step(3, "aiTap", "点击查询按钮")));

            NlpOptimizeResult r = service.optimize(nlp, "p1", null, "rewrite");

            ArgumentCaptor<String> user = ArgumentCaptor.forClass(String.class);
            verify(aiClient).complete(anyString(), user.capture(), anyInt());
            assertThat(user.getValue()).contains("点击查询").doesNotContain("验证码").doesNotContain("上传文件");
            assertThat(r.getSteps()).hasSize(3);
            assertThat(r.getSteps().get(0).getInstruction()).isEqualTo("【动态】 输入验证码 1234");
            assertThat(r.getSteps().get(1).getOperationMethod()).isEqualTo("uploadFile");
            assertThat(r.getSteps().get(1).getStatus()).isEqualTo("optimized");
            assertThat(r.getSteps().get(2).getInstruction()).isEqualTo("点击查询按钮");
            // 透传的原文行不算 AI 产出
            assertThat(r.getSteps().get(0).isAiProduced()).isFalse();
            assertThat(r.getSteps().get(1).isAiProduced()).isFalse();
            assertThat(r.getSteps().get(2).isAiProduced()).isTrue();
        }

        @Test
        @DisplayName("推断信息 / 低置信度 / 带 issues → needs_confirmation")
        void uncertainStepsNeedConfirmation() {
            when(aiClient.complete(anyString(), anyString(), anyInt())).thenReturn(ai(
                    "{\"sourceIndex\":1,\"operationMethod\":\"aiTap\",\"instruction\":\"点击提交按钮\",\"informationSource\":\"inferred\",\"confidence\":80,\"issues\":[]}",
                    "{\"sourceIndex\":1,\"operationMethod\":\"aiTap\",\"instruction\":\"点击保存\",\"informationSource\":\"explicit\",\"confidence\":50,\"issues\":[]}",
                    "{\"sourceIndex\":1,\"operationMethod\":\"aiTap\",\"instruction\":\"点击重置\",\"informationSource\":\"explicit\",\"confidence\":95,\"issues\":[\"未说明点击哪个按钮\"]}"));
            List<NlpOptimizeResult.Step> steps = service.optimize("点一下那个按钮", "p1", null, "rewrite").getSteps();
            assertThat(steps).hasSize(3);
            assertThat(steps).allMatch(s -> "needs_confirmation".equals(s.getStatus()));
        }

        @Test
        @DisplayName("推断信息但置信度高（≥90）→ 保持 optimized，仅通过 informationSource 暴露（与需求文档输出样例一致）")
        void inferredWithHighConfidenceStaysOptimized() {
            when(aiClient.complete(anyString(), anyString(), anyInt())).thenReturn(ai(
                    "{\"sourceIndex\":1,\"operationMethod\":\"aiTap\",\"instruction\":\"点击消息输入框旁边的发送按钮\",\"informationSource\":\"inferred\",\"confidence\":90,\"issues\":[]}"));
            NlpOptimizeResult.Step s = service.optimize("点击发送", "p1", null, "rewrite").getSteps().get(0);
            assertThat(s.getInformationSource()).isEqualTo("inferred");
            assertThat(s.getStatus()).isEqualTo("optimized");
        }

        @Test
        @DisplayName("Prompt 明确要求：跨控件的操作必须拆步；缺页面名称不算关键缺失")
        void promptSplitsAcrossControlsAndIgnoresPageName() {
            assertThat(NlpOptimizeService.SYSTEM_PROMPT)
                    .contains("涉及不同控件的操作必须拆成多步")
                    .contains("缺少页面名称、页面区域不算关键缺失");
        }

        @Test
        @DisplayName("模型漏掉某个原始步骤 → 该行回退原文")
        void missingSourceLineFallsBack() {
            when(aiClient.complete(anyString(), anyString(), anyInt())).thenReturn(ai(step(1, "aiTap", "点击登录按钮")));
            NlpOptimizeResult r = service.optimize("点击登录按钮\n输入账号", "p1", null, "rewrite");
            assertThat(r.getSteps()).hasSize(2);
            assertThat(r.getSteps().get(1).getInstruction()).isEqualTo("输入账号");
            assertThat(r.getSteps().get(1).getStatus()).isEqualTo("manual_review");
        }

        @Test
        @DisplayName("多字段表单填写合并为 formFill：方法 / 类型 / 结构化动作由程序按步骤描述解析")
        void formFillStepCarriesStructuredActions() {
            when(aiClient.complete(anyString(), anyString(), anyInt())).thenReturn(ai(
                    step(1, "formFill", "批量填写：输入[姓名]=张三；选择[用户类型]=企业用户；勾选[协议]"),
                    step(2, "aiTap", "点击保存按钮")));
            NlpOptimizeResult r = service.optimize("填写姓名张三、用户类型选企业用户、勾选协议\n点击保存", "p1", null, "rewrite");
            NlpOptimizeResult.Step form = r.getSteps().get(0);
            assertThat(form.getOperationMethod()).isEqualTo("formFill");
            assertThat(form.getOperationType()).isEqualTo("form");
            assertThat(form.getTarget()).isEqualTo("表单");
            assertThat(form.getStatus()).isEqualTo("optimized");
            assertThat(form.getActions()).extracting("type", "field", "value").containsExactly(
                    tuple("input", "姓名", "张三"), tuple("select", "用户类型", "企业用户"), tuple("check", "协议", ""));
            // 落库文本就是步骤描述本身，执行引擎按同一套语法识别
            assertThat(r.getNlp()).isEqualTo("批量填写：输入[姓名]=张三；选择[用户类型]=企业用户；勾选[协议]\n点击保存按钮");
            assertThat(r.getSteps().get(1).getActions()).isEmpty();
        }

        @Test
        @DisplayName("模型给的 formFill 指令只是写法不标准（漏方括号）→ 程序规范化成标准步骤描述，不回退")
        void nonCanonicalFormFillIsNormalized() {
            when(aiClient.complete(anyString(), anyString(), anyInt())).thenReturn(ai(
                    step(1, "formFill", "批量填写：输入姓名=张三；选择用户类型=企业用户；勾选协议")));
            NlpOptimizeResult.Step s = service.optimize("填写姓名张三、用户类型选企业用户、勾选协议", "p1", null, "rewrite").getSteps().get(0);
            assertThat(s.getInstruction()).isEqualTo("批量填写：输入[姓名]=张三；选择[用户类型]=企业用户；勾选[协议]");
            assertThat(s.getOperationMethod()).isEqualTo("formFill");
            assertThat(s.getStatus()).isEqualTo("optimized");
            assertThat(s.getActions()).hasSize(3);
        }

        @Test
        @DisplayName("模型给出的 formFill 步骤不符合「批量填写：」语法 → 回退原文并标记 manual_review，不盲猜字段")
        void malformedFormFillFallsBack() {
            when(aiClient.complete(anyString(), anyString(), anyInt())).thenReturn(ai(
                    step(1, "formFill", "填写姓名张三"), step(2, "aiTap", "点击保存按钮")));
            NlpOptimizeResult r = service.optimize("填写姓名张三\n点击保存", "p1", null, "rewrite");
            assertThat(r.getSteps().get(0).getInstruction()).isEqualTo("填写姓名张三");
            assertThat(r.getSteps().get(0).getOperationMethod()).isEqualTo("aiAct");
            assertThat(r.getSteps().get(0).getStatus()).isEqualTo("manual_review");
            assertThat(r.getSteps().get(0).getIssues()).anyMatch(s -> s.contains("批量填写"));
            assertThat(r.getSteps().get(1).getStatus()).isEqualTo("optimized");
        }

        @Test
        @DisplayName("已是「批量填写：」的行不送 AI，原样透传并解析出结构化动作")
        void formFillLinePassthrough() {
            when(aiClient.complete(anyString(), anyString(), anyInt())).thenReturn(ai(step(2, "aiTap", "点击保存按钮")));
            NlpOptimizeResult r = service.optimize("批量填写：输入[姓名]=张三；单选[性别]=女\n点击保存", "p1", null, "rewrite");
            ArgumentCaptor<String> user = ArgumentCaptor.forClass(String.class);
            verify(aiClient).complete(anyString(), user.capture(), anyInt());
            assertThat(user.getValue()).doesNotContain("批量填写");
            NlpOptimizeResult.Step form = r.getSteps().get(0);
            assertThat(form.getOperationMethod()).isEqualTo("formFill");
            assertThat(form.getOperationType()).isEqualTo("form");
            assertThat(form.getStatus()).isEqualTo("optimized");
            assertThat(form.getInstruction()).isEqualTo("批量填写：输入[姓名]=张三；单选[性别]=女");
            assertThat(form.getActions()).extracting("type", "field", "value")
                    .containsExactly(tuple("input", "姓名", "张三"), tuple("radio", "性别", "女"));
        }

        @Test
        @DisplayName("「批量填写：」行写得不合规 → 不送 AI，保留原文并标记 manual_review 提示格式")
        void malformedFormFillLineFlagged() {
            when(aiClient.complete(anyString(), anyString(), anyInt())).thenReturn(ai(step(2, "aiTap", "点击保存按钮")));
            NlpOptimizeResult.Step s = service.optimize("批量填写：点击[保存]\n点击保存", "p1", null, "rewrite").getSteps().get(0);
            assertThat(s.getInstruction()).isEqualTo("批量填写：点击[保存]");
            assertThat(s.getOperationMethod()).isEqualTo("aiAct");
            assertThat(s.getStatus()).isEqualTo("manual_review");
            assertThat(s.getIssues()).anyMatch(x -> x.contains("批量填写步骤格式无法识别"));
            assertThat(s.getActions()).isEmpty();
        }

        @Test
        @DisplayName("Prompt 说明：多字段表单填写合并为 formFill，并给出步骤描述语法")
        void promptTeachesFormFill() {
            assertThat(NlpOptimizeService.SYSTEM_PROMPT)
                    .contains("formFill")
                    .contains("批量填写：输入[字段名]=值")
                    .contains("点击按钮、保存提交、结果验证不要放进 formFill");
        }

        @Test
        @DisplayName("模型给出的 uploadFile 步骤写法不标准 → 改写为「上传文件 <路径> 到<控件>」，操作类型保留 uploadFile")
        void uploadStepNormalized() {
            when(aiClient.complete(anyString(), anyString(), anyInt())).thenReturn(ai(
                    step(1, "uploadFile", "选择文件 C:/test/demo.pdf 并点击上传按钮")));
            NlpOptimizeResult.Step s = service.optimize("选择文件 C:/test/demo.pdf 并点击上传按钮", "p1", null, "rewrite").getSteps().get(0);
            assertThat(s.getInstruction()).isEqualTo("上传文件 C:/test/demo.pdf 到上传按钮");
            assertThat(s.getOperationMethod()).isEqualTo("uploadFile");
            assertThat(s.getStatus()).isEqualTo("optimized");
        }

        @Test
        @DisplayName("模型把上传写成通用操作（aiAct）时同样改成标准写法")
        void uploadAiActNormalized() {
            when(aiClient.complete(anyString(), anyString(), anyInt())).thenReturn(ai(
                    step(1, "aiAct", "把 C:/files/合同.pdf 上传到附件区")));
            NlpOptimizeResult.Step s = service.optimize("把 C:/files/合同.pdf 上传到附件区", "p1", null, "rewrite").getSteps().get(0);
            assertThat(s.getInstruction()).isEqualTo("上传文件 C:/files/合同.pdf 到附件区");
            assertThat(s.getOperationMethod()).isEqualTo("uploadFile");
        }

        @Test
        @DisplayName("模型标了 uploadFile 但指令里找不到文件路径 → 回退原文并提示")
        void uploadWithoutPathFallsBack() {
            when(aiClient.complete(anyString(), anyString(), anyInt())).thenReturn(ai(step(1, "uploadFile", "上传刚才的文件")));
            NlpOptimizeResult.Step s = service.optimize("上传刚才的文件", "p1", null, "rewrite").getSteps().get(0);
            assertThat(s.getInstruction()).isEqualTo("上传刚才的文件");
            assertThat(s.getStatus()).isEqualTo("manual_review");
            assertThat(s.getIssues()).anyMatch(x -> x.contains("上传"));
        }

        @Test
        @DisplayName("Prompt 说明：上传步骤的标准写法")
        void promptTeachesUpload() {
            assertThat(NlpOptimizeService.SYSTEM_PROMPT)
                    .contains("上传文件 <完整路径> 到<上传控件描述>")
                    .contains("uploadFile");
        }

        @Test
        @DisplayName("指令中的换行被压成空格，保证一步一行")
        void newlinesCollapsed() {            // 模型输出的是合法 JSON：指令内的换行以转义 \n 出现
            when(aiClient.complete(anyString(), anyString(), anyInt())).thenReturn(ai(
                    step(1, "aiInput", "第一行\\n第二行")));
            NlpOptimizeResult r = service.optimize("输入多行内容", "p1", null, "rewrite");
            assertThat(r.getNlp()).isEqualTo("第一行 第二行");
        }
    }

    @Nested
    @DisplayName("参数化（full 模式）")
    class Full {

        @Test
        @DisplayName("参数化后 formFill 的结构化动作与最终步骤文本保持一致")
        void formFillActionsFollowParameterization() {
            when(aiClient.complete(anyString(), anyString(), anyInt())).thenReturn(ai(step(1, "formFill", "批量填写：输入[账号]=admin01")));
            Environment env = new Environment();
            env.setVariables("{\"账号\":\"admin01\"}");
            when(environmentService.resolveEffective("p1", "e1")).thenReturn(env);
            when(parameterizationService.propose(anyString(), ArgumentMatchers.<Map<String, String>>any())).thenAnswer(inv -> {
                NlpParameterizationService.Proposal p = new NlpParameterizationService.Proposal();
                NlpParameterizationService.Item exact = new NlpParameterizationService.Item();
                exact.setVariable("客户.账号");
                exact.setKind("exact");
                exact.setText("admin01");
                exact.setOccurrences(occ(0));
                p.setItems(List.of(exact));
                return p;
            });
            when(parameterizationService.apply(anyString(), isNull(), any())).thenAnswer(inv -> {
                NlpParameterizationService.ApplyResult r = new NlpParameterizationService.ApplyResult();
                r.setNlp("批量填写：输入[账号]=${客户.账号}");
                r.setNlpReplaced(1);
                return r;
            });

            NlpOptimizeResult.Step s = service.optimize("输入账号 admin01", "p1", "e1", "full").getSteps().get(0);

            assertThat(s.getInstruction()).isEqualTo("批量填写：输入[账号]=${客户.账号}");
            assertThat(s.getActions()).extracting("type", "field", "value").containsExactly(tuple("input", "账号", "${客户.账号}"));
            assertThat(s.getParameters()).containsExactly("客户.账号");
            assertThat(s.getStatus()).isEqualTo("optimized");
        }

        @Test
        @DisplayName("只自动应用 exact 候选；disambiguate / semantic 仅作为建议")
        void appliesExactOnly() {
            when(aiClient.complete(anyString(), anyString(), anyInt())).thenReturn(ai(
                    step(1, "aiInput", "在账号框输入 admin01"),
                    step(2, "aiInput", "在密码框输入 admin01")));
            Environment env = new Environment();
            env.setVariables("{\"账号\":\"admin01\"}");
            when(environmentService.resolveEffective("p1", "e1")).thenReturn(env);
            when(parameterizationService.propose(anyString(), ArgumentMatchers.<Map<String, String>>any())).thenAnswer(inv -> {
                NlpParameterizationService.Proposal p = new NlpParameterizationService.Proposal();
                NlpParameterizationService.Item exact = new NlpParameterizationService.Item();
                exact.setVariable("客户.账号");
                exact.setKind("exact");
                exact.setText("admin01");
                exact.setOccurrences(occ(0, 1));
                NlpParameterizationService.Item semantic = new NlpParameterizationService.Item();
                semantic.setVariable("客户.密码");
                semantic.setKind("semantic");
                semantic.setText("admin01");
                p.setItems(List.of(exact, semantic));
                return p;
            });
            when(parameterizationService.apply(anyString(), isNull(), any())).thenAnswer(inv -> {
                NlpParameterizationService.ApplyResult r = new NlpParameterizationService.ApplyResult();
                r.setNlp("在账号框输入 ${客户.账号}\n在密码框输入 admin01");
                r.setNlpReplaced(1);
                return r;
            });

            NlpOptimizeResult r = service.optimize("输入账号 admin01\n输入密码 admin01", "p1", "e1", "full");

            assertThat(r.getMode()).isEqualTo("full");
            assertThat(r.getNlp()).isEqualTo("在账号框输入 ${客户.账号}\n在密码框输入 admin01");
            assertThat(r.getAppliedParameters()).containsExactly("客户.账号");
            assertThat(r.getSuggestions()).hasSize(1);
            @SuppressWarnings("unchecked")
            ArgumentCaptor<List<com.smarttesting.platform.model.ParameterizeSelection>> sel = ArgumentCaptor.forClass(List.class);
            verify(parameterizationService).apply(anyString(), isNull(), sel.capture());
            assertThat(sel.getValue()).hasSize(1);
            assertThat(sel.getValue().get(0).getKind()).isEqualTo("exact");
            // 气泡指令与分段取自参数化后的最终文本
            assertThat(r.getSteps().get(0).getInstruction()).isEqualTo("在账号框输入 ${客户.账号}");
            assertThat(r.getSteps().get(0).getSegments()).extracting("type").containsExactly("text", "parameter");
        }

        @Test
        @DisplayName("同值多变量：最可能的结果直接替换并标为待确认，候选按可能性排序返回")
        void ambiguousItemAppliedAsGuess() {
            when(aiClient.complete(anyString(), anyString(), anyInt())).thenReturn(ai(
                    step(1, "aiInput", "在账号框输入 admin01"),
                    step(2, "aiTap", "打开 http://a.com/home")));
            Environment env = new Environment();
            env.setVariables("{\"客户.账号\":\"admin01\",\"baseUrl\":\"http://a.com\",\"BaseUrl\":\"http://a.com\"}");
            when(environmentService.resolveEffective("p1", "e1")).thenReturn(env);
            when(parameterizationService.propose(anyString(), ArgumentMatchers.<Map<String, String>>any())).thenAnswer(inv -> {
                NlpParameterizationService.Proposal p = new NlpParameterizationService.Proposal();
                NlpParameterizationService.Item exact = new NlpParameterizationService.Item();
                exact.setVariable("客户.账号");
                exact.setKind("exact");
                exact.setText("admin01");
                exact.setOccurrences(occ(0));
                NlpParameterizationService.Item ambiguous = new NlpParameterizationService.Item();
                ambiguous.setVariable("baseUrl");
                ambiguous.setKind("disambiguate");
                ambiguous.setText("http://a.com");
                ambiguous.setCandidates(new ArrayList<>(List.of("BaseUrl", "baseUrl")));
                ambiguous.setOccurrences(occ(0));
                p.setItems(List.of(exact, ambiguous));
                return p;
            });
            when(parameterizationService.apply(anyString(), isNull(), any())).thenAnswer(inv -> {
                NlpParameterizationService.ApplyResult r = new NlpParameterizationService.ApplyResult();
                r.setNlp("在账号框输入 ${客户.账号}\n打开 ${baseUrl}/home");
                r.setNlpReplaced(2);
                return r;
            });

            NlpOptimizeResult r = service.optimize("输入 admin01\n打开 http://a.com/home", "p1", "e1", "full");

            assertThat(r.getNlp()).isEqualTo("在账号框输入 ${客户.账号}\n打开 ${baseUrl}/home");
            // 精确匹配是可信的；推测的单独列出，不混进 appliedParameters
            assertThat(r.getAppliedParameters()).containsExactly("客户.账号");
            assertThat(r.getGuessedParameters()).containsExactly("baseUrl");
            assertThat(r.getSuggestions()).isEmpty();
            // 候选：当前选择排第一（模型没给选择时是规则兜底），其余按路径浅 → 字典序
            assertThat(r.getCandidates()).hasSize(1);
            NlpOptimizeResult.Candidate candidate = r.getCandidates().get(0);
            assertThat(candidate.getKind()).isEqualTo("ambiguous");
            assertThat(candidate.getText()).isEqualTo("http://a.com");
            assertThat(candidate.getVariable()).isEqualTo("baseUrl");
            assertThat(candidate.getOptions()).extracting("variable", "source").containsExactly(
                    org.assertj.core.groups.Tuple.tuple("baseUrl", "rule"), org.assertj.core.groups.Tuple.tuple("BaseUrl", "rule"));
            // 推测落到的步骤标为待确认，并说明原因
            assertThat(r.getSteps().get(0).getStatus()).isEqualTo("optimized");
            assertThat(r.getSteps().get(1).getStatus()).isEqualTo("needs_confirmation");
            assertThat(r.getSteps().get(1).getIssues()).anyMatch(i -> i.contains("baseUrl") && i.contains("推测"));
            assertThat(r.getSummary()).contains("推测参数化 1 项");
        }

        @Test
        @DisplayName("语义推测的映射同样直接替换并标为待确认，候选带当前值")
        void semanticItemAppliedAsGuess() {
            when(aiClient.complete(anyString(), anyString(), anyInt())).thenReturn(ai(step(1, "aiTap", "打开测试环境地址")));
            Environment env = new Environment();
            env.setVariables("{\"baseUrl\":\"http://a.com\"}");
            when(environmentService.resolveEffective("p1", "e1")).thenReturn(env);
            when(parameterizationService.propose(anyString(), ArgumentMatchers.<Map<String, String>>any())).thenAnswer(inv -> {
                NlpParameterizationService.Proposal p = new NlpParameterizationService.Proposal();
                NlpParameterizationService.Item semantic = new NlpParameterizationService.Item();
                semantic.setVariable("env.baseUrl");
                semantic.setKind("semantic");
                semantic.setText("测试环境地址");
                semantic.setOccurrences(occ(0));
                p.setItems(List.of(semantic));
                return p;
            });
            when(parameterizationService.apply(anyString(), isNull(), any())).thenAnswer(inv -> {
                NlpParameterizationService.ApplyResult r = new NlpParameterizationService.ApplyResult();
                r.setNlp("打开 ${env.baseUrl}");
                r.setNlpReplaced(1);
                return r;
            });

            NlpOptimizeResult r = service.optimize("打开测试环境地址", "p1", "e1", "full");

            assertThat(r.getNlp()).isEqualTo("打开 ${env.baseUrl}");
            assertThat(r.getGuessedParameters()).containsExactly("env.baseUrl");
            assertThat(r.getCandidates().get(0).getKind()).isEqualTo("semantic");
            assertThat(r.getCandidates().get(0).getOptions()).extracting("variable", "value")
                    .containsExactly(org.assertj.core.groups.Tuple.tuple("env.baseUrl", "http://a.com"));
            assertThat(r.getSteps().get(0).getStatus()).isEqualTo("needs_confirmation");
            @SuppressWarnings("unchecked")
            ArgumentCaptor<List<com.smarttesting.platform.model.ParameterizeSelection>> sel = ArgumentCaptor.forClass(List.class);
            verify(parameterizationService).apply(anyString(), isNull(), sel.capture());
            assertThat(sel.getValue().get(0).getKind()).isEqualTo("semantic");
        }

        @Test
        @DisplayName("推测项在优化后的文本里找不到出现位置 → 不替换，仍只给文字建议")
        void guessWithoutOccurrenceStaysSuggestion() {
            when(aiClient.complete(anyString(), anyString(), anyInt())).thenReturn(ai(step(1, "aiTap", "点击登录")));
            Environment env = new Environment();
            env.setVariables("{\"baseUrl\":\"http://a.com\"}");
            when(environmentService.resolveEffective("p1", "e1")).thenReturn(env);
            NlpParameterizationService.Proposal p = new NlpParameterizationService.Proposal();
            NlpParameterizationService.Item semantic = new NlpParameterizationService.Item();
            semantic.setVariable("baseUrl");
            semantic.setKind("semantic");
            semantic.setText("测试环境地址");
            p.setItems(List.of(semantic));
            when(parameterizationService.propose(anyString(), ArgumentMatchers.<Map<String, String>>any())).thenReturn(p);

            NlpOptimizeResult r = service.optimize("点击登录", "p1", "e1", "full");

            assertThat(r.getNlp()).isEqualTo("点击登录");
            assertThat(r.getGuessedParameters()).isEmpty();
            assertThat(r.getCandidates()).isEmpty();
            assertThat(r.getSuggestions()).hasSize(1);
            assertThat(r.getSteps().get(0).getStatus()).isEqualTo("optimized");
            verify(parameterizationService, never()).apply(anyString(), any(), any());
        }

        @Test
        @DisplayName("未选环境或环境无变量 → 不调用参数化")
        void noEnvironmentSkipsParameterization() {
            when(aiClient.complete(anyString(), anyString(), anyInt())).thenReturn(ai(step(1, "aiTap", "点击登录")));
            when(environmentService.resolveEffective("p1", null)).thenReturn(null);

            NlpOptimizeResult r = service.optimize("点击登录", "p1", null, "full");

            assertThat(r.getAppliedParameters()).isEmpty();
            verifyNoInteractions(parameterizationService);
        }

        @Test
        @DisplayName("参数化导致行数变化 → 放弃本次替换并给出告警")
        void lineCountChangeAbortsApply() {
            when(aiClient.complete(anyString(), anyString(), anyInt())).thenReturn(ai(step(1, "aiInput", "输入 admin01"), step(2, "aiTap", "点击登录")));
            Environment env = new Environment();
            env.setVariables("{\"账号\":\"admin01\"}");
            when(environmentService.resolveEffective(eq("p1"), any())).thenReturn(env);
            NlpParameterizationService.Proposal p = new NlpParameterizationService.Proposal();
            NlpParameterizationService.Item exact = new NlpParameterizationService.Item();
            exact.setVariable("客户.账号");
            exact.setKind("exact");
            exact.setText("admin01");
            exact.setOccurrences(occ(0));
            p.setItems(List.of(exact));
            when(parameterizationService.propose(anyString(), ArgumentMatchers.<Map<String, String>>any())).thenReturn(p);
            NlpParameterizationService.ApplyResult bad = new NlpParameterizationService.ApplyResult();
            bad.setNlp("输入 ${客户.账号}");
            when(parameterizationService.apply(anyString(), isNull(), any())).thenReturn(bad);

            NlpOptimizeResult r = service.optimize("输入 admin01\n点击登录", "p1", "e1", "full");

            assertThat(r.getNlp()).isEqualTo("输入 admin01\n点击登录");
            assertThat(r.getAppliedParameters()).isEmpty();
            assertThat(r.getWarnings()).anyMatch(w -> w.contains("行数"));
        }
    }

    @Nested
    @DisplayName("失败不降级")
    class Failures {

        @Test
        @DisplayName("AI 不可用或调用失败 → 抛出异常，不返回未优化内容")
        void aiFailureThrows() {
            when(aiClient.complete(anyString(), anyString(), anyInt())).thenThrow(new IllegalStateException("AI configuration is unavailable"));
            assertThatThrownBy(() -> service.optimize("点击登录", "p1", null, "rewrite"))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("AI");
        }

        @Test
        @DisplayName("模型输出不是合法 JSON / 无步骤 → 抛出异常")
        void badOutputThrows() {
            when(aiClient.complete(anyString(), anyString(), anyInt())).thenReturn("抱歉，我无法处理");
            assertThatThrownBy(() -> service.optimize("点击登录", "p1", null, "rewrite"))
                    .isInstanceOf(IllegalStateException.class);
        }

        @Test
        @DisplayName("空输入 → IllegalArgumentException（400）")
        void blankRejected() {
            assertThatThrownBy(() -> service.optimize("  \n ", "p1", null, "rewrite"))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }
}
