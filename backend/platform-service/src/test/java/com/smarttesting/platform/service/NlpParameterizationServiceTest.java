package com.smarttesting.platform.service;

import com.smarttesting.platform.model.ParameterizeSelection;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * NLP 自动参数化：本地精确匹配规则、AI 结果校验与降级、apply 纯函数。
 */
@ExtendWith(MockitoExtension.class)
class NlpParameterizationServiceTest {

    @Mock private ParameterizationAiClient aiClient;
    @InjectMocks private NlpParameterizationService service;

    private static Map<String, String> vars(String... kv) {
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put(kv[i], kv[i + 1]);
        return m;
    }

    @Nested
    @DisplayName("本地精确匹配")
    class Exact {

        @Test
        @DisplayName("变量值逐字出现 → exact 候选，带行号与替换后对照")
        void basic() {
            NlpParameterizationService.Proposal p = service.propose("打开首页\n在客户姓名框输入 张三 并保存", vars("custName", "张三"));
            assertThat(p.getItems()).hasSize(1);
            NlpParameterizationService.Item item = p.getItems().get(0);
            assertThat(item.getVariable()).isEqualTo("custName");
            assertThat(item.getKind()).isEqualTo("exact");
            assertThat(item.getText()).isEqualTo("张三");
            assertThat(item.getOccurrences()).hasSize(1);
            NlpParameterizationService.Occurrence o = item.getOccurrences().get(0);
            assertThat(o.getLine()).isEqualTo(2);
            assertThat(o.getBefore()).isEqualTo("在客户姓名框输入 张三 并保存");
            assertThat(o.getAfter()).isEqualTo("在客户姓名框输入 ${custName} 并保存");
        }

        @Test
        @DisplayName("字母数字边界：test 不匹配 test111 里的 test")
        void boundary() {
            NlpParameterizationService.Proposal p = service.propose("输入 test111 作为账号，再输入 test", vars("account", "test"));
            assertThat(p.getItems()).hasSize(1);
            assertThat(p.getItems().get(0).getOccurrences()).hasSize(1);
            assertThat(p.getItems().get(0).getOccurrences().get(0).getAfter()).isEqualTo("输入 test111 作为账号，再输入 ${account}");
        }

        @Test
        @DisplayName("长度 < 3 的 ASCII 值不参与；含汉字的 2 位值（姓名）参与")
        void shortValue() {
            assertThat(service.propose("输入年龄 25", vars("age", "25")).getItems()).isEmpty();
            assertThat(service.propose("输入年龄 25", vars("age", "25", "label", "年龄")).getItems()).hasSize(1);
        }

        @Test
        @DisplayName("大小写敏感")
        void caseSensitive() {
            assertThat(service.propose("输入 Test", vars("account", "test")).getItems()).isEmpty();
        }

        @Test
        @DisplayName("已有占位符与转义 token 区域内不匹配")
        void protectedRanges() {
            assertThat(service.propose("输入 ${custName} 和 $${other}", vars("cust", "cust", "other", "other")).getItems()).isEmpty();
        }

        @Test
        @DisplayName("同值多变量 → disambiguate，保留候选；无 AI 选择时按路径浅→字典序兜底")
        void ambiguous() {
            NlpParameterizationService.Proposal p = service.propose("输入 zhangsan", vars("adminUser", "zhangsan", "backupUser", "zhangsan"));
            assertThat(p.getItems()).hasSize(1);
            NlpParameterizationService.Item item = p.getItems().get(0);
            assertThat(item.getKind()).isEqualTo("disambiguate");
            assertThat(item.getCandidates()).containsExactly("adminUser", "backupUser");
            assertThat(item.getVariable()).isEqualTo("adminUser");
        }

        @Test
        @DisplayName("同值多变量、层级不同 → 路径层级浅者优先")
        void ambiguousShallowFirst() {
            NlpParameterizationService.Proposal p = service.propose("输入 zhangsan",
                    vars("贷款[0].主贷人.姓名", "zhangsan", "custName", "zhangsan"));
            assertThat(p.getItems().get(0).getVariable()).isEqualTo("custName");
        }

        @Test
        @DisplayName("嵌套路径：值命中的是数组第 2 组，精确匹配不受数组折叠影响")
        void exactOnSecondArrayElement() {
            NlpParameterizationService.Proposal p = service.propose("输入 8888",
                    vars("贷款[0].贷款编号", "1212", "贷款[1].贷款编号", "8888"));
            assertThat(p.getItems()).hasSize(1);
            assertThat(p.getItems().get(0).getVariable()).isEqualTo("贷款[1].贷款编号");
        }

        @Test
        @DisplayName("重叠取最长（起点相同）；不同起点重叠保留靠前者")
        void longestWins() {
            NlpParameterizationService.Proposal p = service.propose("打开 http://a.com/home", vars("baseUrl", "http://a.com", "homeUrl", "http://a.com/home"));
            assertThat(p.getItems()).hasSize(1);
            assertThat(p.getItems().get(0).getVariable()).isEqualTo("homeUrl");
        }

        @Test
        @DisplayName("变量值首尾空白按 trim 匹配；多处出现各有序号")
        void trimAndMultiple() {
            NlpParameterizationService.Proposal p = service.propose("输入 张三\n再输入 张三", vars("custName", "  张三 "));
            assertThat(p.getItems().get(0).getOccurrences()).extracting(NlpParameterizationService.Occurrence::getIndex).containsExactly(0, 1);
        }

        @Test
        @DisplayName("没有变量时不调 AI")
        void noVariablesNoAi() {
            assertThat(service.propose("输入 abc", Map.of()).getItems()).isEmpty();
            verify(aiClient, never()).complete(anyString(), anyString());
        }
    }

    @Nested
    @DisplayName("AI 语义补充")
    class Propose {

        @Test
        @DisplayName("合法 semantic 映射保留；prompt 只带已出现变量的值")
        void semanticKept() {
            when(aiClient.complete(anyString(), anyString())).thenReturn(
                    "{\"mappings\":[{\"variable\":\"baseUrl\",\"text\":\"测试环境地址\"}],\"disambiguate\":[]}");
            NlpParameterizationService.Proposal p = service.propose("打开 测试环境地址 并登录，输入 张三",
                    vars("baseUrl", "http://a.com", "custName", "张三", "pwd", "secret123"));
            assertThat(p.getAiSkipped()).isNull();
            assertThat(p.getItems()).extracting(NlpParameterizationService.Item::getKind).containsExactly("exact", "semantic");
            NlpParameterizationService.Item sem = p.getItems().get(1);
            assertThat(sem.getVariable()).isEqualTo("baseUrl");
            assertThat(sem.getText()).isEqualTo("测试环境地址");
            assertThat(sem.getOccurrences().get(0).getAfter()).isEqualTo("打开 ${baseUrl} 并登录，输入 张三");
            ArgumentCaptor<String> user = ArgumentCaptor.forClass(String.class);
            verify(aiClient).complete(anyString(), user.capture());
            assertThat(user.getValue()).contains("\"custName\"").contains("张三");
            assertThat(user.getValue()).doesNotContain("secret123").contains("\"pwd\"");
        }

        @Test
        @DisplayName("未知变量 / 不在原文 / 等于变量值 / 与精确重叠 的映射全部丢弃")
        void invalidMappingsDropped() {
            when(aiClient.complete(anyString(), anyString())).thenReturn("```json\n" +
                    "{\"mappings\":[{\"variable\":\"nope\",\"text\":\"张三\"}," +
                    "{\"variable\":\"baseUrl\",\"text\":\"不存在的片段\"}," +
                    "{\"variable\":\"baseUrl\",\"text\":\"http://a.com\"}," +
                    "{\"variable\":\"baseUrl\",\"text\":\"输入 张三\"}," +
                    "{\"variable\":\"baseUrl\",\"text\":\"打开\"}],\"disambiguate\":[]}");
            NlpParameterizationService.Proposal p = service.propose("打开 http://a.com，输入 张三", vars("baseUrl", "http://a.com", "custName", "张三"));
            assertThat(p.getItems()).hasSize(3);
            assertThat(p.getItems()).extracting(NlpParameterizationService.Item::getKind).containsExactly("exact", "exact", "semantic");
            NlpParameterizationService.Item sem = p.getItems().get(2);
            assertThat(sem.getText()).isEqualTo("打开");
        }

        @Test
        @DisplayName("disambiguate：AI 选择有效候选则采用；无效候选忽略；未给出则兜底")
        void disambiguate() {
            when(aiClient.complete(anyString(), anyString())).thenReturn(
                    "{\"mappings\":[],\"disambiguate\":[{\"text\":\"zhangsan\",\"variable\":\"backupUser\"},{\"text\":\"13800000000\",\"variable\":\"nope\"}]}");
            NlpParameterizationService.Proposal p = service.propose("输入 zhangsan，电话 13800000000",
                    vars("adminUser", "zhangsan", "backupUser", "zhangsan", "phoneA", "13800000000", "phoneB", "13800000000"));
            assertThat(p.getItems()).hasSize(2);
            assertThat(p.getAiSkipped()).as("aiSkipped").isNull();
            assertThat(p.getItems().get(0).getVariable()).isEqualTo("backupUser");
            // 电话同值多变量：AI 给的候选非法 → 回落到路径字典序兜底（phoneA）
            assertThat(p.getItems().get(1).getVariable()).isEqualTo("phoneA");
            assertThat(p.getItems().get(1).getCandidates()).containsExactly("phoneA", "phoneB");
        }

        @Test
        @DisplayName("AI 未配置 / 调用异常 / 输出不合法 → 降级仅精确匹配并带原因")
        void degrade() {
            when(aiClient.complete(anyString(), anyString())).thenThrow(new IllegalStateException("AI configuration is unavailable"));
            NlpParameterizationService.Proposal p = service.propose("输入 张三", vars("custName", "张三"));
            assertThat(p.getAiSkipped()).contains("AI configuration is unavailable");
            assertThat(p.getItems()).hasSize(1);
            assertThat(p.getItems().get(0).getKind()).isEqualTo("exact");

            org.mockito.Mockito.doReturn("这不是 JSON").when(aiClient).complete(anyString(), anyString());
            NlpParameterizationService.Proposal p2 = service.propose("输入 张三", vars("custName", "张三"));
            assertThat(p2.getAiSkipped()).isNotBlank();
            assertThat(p2.getItems()).hasSize(1);
        }

        @Test
        @DisplayName("数组折叠：发给 AI 的清单只含第 1 组，但 AI 输出第 2 组下标仍被接受")
        void arrayFoldedAndIndexAccepted() {
            when(aiClient.complete(anyString(), anyString())).thenReturn(
                    "{\"mappings\":[{\"variable\":\"贷款[1].贷款编号\",\"text\":\"第二笔编号\"}],\"disambiguate\":[]}");
            Map<String, String> vars = new LinkedHashMap<>();
            vars.put("贷款[0].贷款编号", "1212");
            vars.put("贷款[1].贷款编号", "8888");
            ArgumentCaptor<String> user = ArgumentCaptor.forClass(String.class);
            NlpParameterizationService.Proposal p = service.propose("输入 第二笔编号", vars);
            verify(aiClient).complete(anyString(), user.capture());
            assertThat(user.getValue()).contains("贷款[0].贷款编号").doesNotContain("贷款[1].贷款编号");
            assertThat(p.getItems()).hasSize(1);
            assertThat(p.getItems().get(0).getVariable()).isEqualTo("贷款[1].贷款编号");
            assertThat(p.getItems().get(0).getOccurrences().get(0).getAfter()).isEqualTo("输入 ${贷款[1].贷款编号}");
        }

        @Test
        @DisplayName("AI 返回与清单结构不符的路径 → 丢弃")
        void structuralMismatchDropped() {
            when(aiClient.complete(anyString(), anyString())).thenReturn(
                    "{\"mappings\":[{\"variable\":\"贷款[0].不存在的字段\",\"text\":\"第二笔编号\"}],\"disambiguate\":[]}");
            Map<String, String> vars = new LinkedHashMap<>();
            vars.put("贷款[0].贷款编号", "1212");
            NlpParameterizationService.Proposal p = service.propose("输入 第二笔编号", vars);
            assertThat(p.getItems()).isEmpty();
        }

        @Test
        @DisplayName("AI 返回空列表 → 无 semantic，不记 aiSkipped")
        void emptyAiResult() {
            when(aiClient.complete(anyString(), anyString())).thenReturn("{\"mappings\":[]}");
            NlpParameterizationService.Proposal p = service.propose("输入 张三", vars("custName", "张三"));
            assertThat(p.getAiSkipped()).isNull();
            assertThat(p.getItems()).hasSize(1);
        }

        @Test
        @DisplayName("semantic 映射可带 also：其它可能的变量按可能性从高到低保留；不存在或与首选重复的丢弃")
        void semanticAlternatives() {
            when(aiClient.complete(anyString(), anyString())).thenReturn(
                    "{\"mappings\":[{\"variable\":\"baseUrl\",\"text\":\"测试环境地址\",\"also\":[\"homeUrl\",\"nope\",\"baseUrl\"]}],\"disambiguate\":[]}");
            NlpParameterizationService.Proposal p = service.propose("打开测试环境地址",
                    vars("baseUrl", "http://a.com", "homeUrl", "http://a.com/home"));
            assertThat(p.getItems()).hasSize(1);
            assertThat(p.getItems().get(0).getAlternatives()).containsExactly("homeUrl");
        }

        @Test
        @DisplayName("新变量建议：环境里没有的取值由模型起变量名；逐字出现在原文、不与已有匹配重叠、不与现有变量重名才采纳")
        void newVariableSuggestions() {
            when(aiClient.complete(anyString(), anyString())).thenReturn(
                    "{\"mappings\":[{\"variable\":\"custName\",\"text\":\"张三\"}],\"disambiguate\":[],\"newVariables\":["
                            + "{\"text\":\"13800138000\",\"name\":\"mobile\",\"reason\":\"手机号\"},"
                            + "{\"text\":\"不在原文\",\"name\":\"ghost\",\"reason\":\"原文没有\"},"
                            + "{\"text\":\"张三\",\"name\":\"taken\",\"reason\":\"与已有匹配重叠\"},"
                            + "{\"text\":\"李四\",\"name\":\"custName\",\"reason\":\"与现有变量重名\"},"
                            + "{\"text\":\"王五\",\"name\":\"bad name!\",\"reason\":\"变量名非法\"},"
                            + "{\"text\":\"13800138000\",\"name\":\"phone\",\"reason\":\"同一取值重复\"}]}");
            NlpParameterizationService.Proposal p = service.propose("输入张三的手机号13800138000",
                    vars("custName", "张三"));
            assertThat(p.getNewVariables()).hasSize(1);
            NlpParameterizationService.NewItem n = p.getNewVariables().get(0);
            assertThat(n.getText()).isEqualTo("13800138000");
            assertThat(n.getName()).isEqualTo("mobile");
            assertThat(n.getReason()).isEqualTo("手机号");
            assertThat(n.getOccurrences()).hasSize(1);
            assertThat(n.getOccurrences().get(0).getAfter()).isEqualTo("输入张三的手机号${mobile}");
            ArgumentCaptor<String> user = ArgumentCaptor.forClass(String.class);
            verify(aiClient).complete(anyString(), user.capture());
            assertThat(user.getValue()).contains("newVariables");
        }

        @Test
        @DisplayName("模型没有给出 newVariables 时建议为空列表")
        void noNewVariables() {
            when(aiClient.complete(anyString(), anyString())).thenReturn("{\"mappings\":[],\"disambiguate\":[]}");
            NlpParameterizationService.Proposal p = service.propose("输入张三", vars("custName", "张三"));
            assertThat(p.getNewVariables()).isEmpty();
        }

        @Test
        @DisplayName("rankOptions：同值多变量时当前选择排第一，其余候选按路径浅 → 字典序跟上，并标注来源")
        void rankOptionsAmbiguous() {
            Map<String, String> vars = vars("adminUser", "zhangsan", "backupUser", "zhangsan", "a.b.c", "zhangsan");
            NlpParameterizationService.Item item = new NlpParameterizationService.Item();
            item.setKind(NlpParameterizationService.KIND_DISAMBIGUATE);
            item.setVariable("backupUser");
            item.setCandidates(List.of("adminUser", "backupUser", "a.b.c"));

            item.setAiDecided(true);
            assertThat(NlpParameterizationService.rankOptions(item, vars)).extracting("variable", "value", "source").containsExactly(
                    tuple("backupUser", "zhangsan", "ai"), tuple("adminUser", "zhangsan", "rule"), tuple("a.b.c", "zhangsan", "rule"));

            item.setAiDecided(false);
            assertThat(NlpParameterizationService.rankOptions(item, vars)).extracting("variable", "source").containsExactly(
                    tuple("backupUser", "rule"), tuple("adminUser", "rule"), tuple("a.b.c", "rule"));
        }

        @Test
        @DisplayName("rankOptions：semantic 映射是 AI 的选择在前、also 跟后；精确匹配只有一个")
        void rankOptionsSemantic() {
            Map<String, String> vars = vars("baseUrl", "http://a.com", "homeUrl", "http://a.com/home", "custName", "张三");
            NlpParameterizationService.Item item = new NlpParameterizationService.Item();
            item.setKind(NlpParameterizationService.KIND_SEMANTIC);
            item.setVariable("baseUrl");
            item.setAiDecided(true);
            item.setAlternatives(List.of("homeUrl"));
            assertThat(NlpParameterizationService.rankOptions(item, vars)).extracting("variable", "source").containsExactly(
                    tuple("baseUrl", "ai"), tuple("homeUrl", "ai"));

            NlpParameterizationService.Item exact = new NlpParameterizationService.Item();
            exact.setKind(NlpParameterizationService.KIND_EXACT);
            exact.setVariable("custName");
            assertThat(NlpParameterizationService.rankOptions(exact, vars)).extracting("variable", "source").containsExactly(
                    tuple("custName", "exact"));
        }
    }

    @Nested
    @DisplayName("流式提案与校验 trace")
    class Streaming {

        @SuppressWarnings("unchecked")
        private void stubStream(String reasoning, String content) {
            org.mockito.Mockito.doAnswer(inv -> {
                java.util.function.Consumer<String> onReasoning = inv.getArgument(2);
                java.util.function.Consumer<String> onContent = inv.getArgument(3);
                if (reasoning != null) onReasoning.accept(reasoning);
                if (content != null) onContent.accept(content);
                return null;
            }).when(aiClient).stream(anyString(), anyString(), any(), any());
        }

        @Test
        @DisplayName("事件顺序 exact → variables → reasoning → ai；精确匹配不依赖 AI；语义结果追加在末尾")
        void eventOrder() {
            stubStream("先看变量描述…",
                    "{\"mappings\":[{\"variable\":\"baseUrl\",\"text\":\"测试环境地址\"}],\"disambiguate\":[]}");
            List<String> names = new ArrayList<>();
            List<Object> payloads = new ArrayList<>();
            NlpParameterizationService.Proposal p = service.proposeStreaming("打开 测试环境地址，输入 张三",
                    vars("custName", "张三", "pwd", "secret123", "baseUrl", "http://a.com"),
                    (name, data) -> { names.add(name); payloads.add(data); });
            assertThat(names).containsExactly("exact", "variables", "reasoning", "ai");
            assertThat(p.getAiSkipped()).isNull();
            assertThat(p.getItems()).extracting(NlpParameterizationService.Item::getKind).containsExactly("exact", "semantic");

            NlpParameterizationService.StageData exact = (NlpParameterizationService.StageData) payloads.get(0);
            assertThat(((List<NlpParameterizationService.Item>) exact.get("items"))).hasSize(1);
            assertThat((Long) exact.get("elapsedMs")).isGreaterThanOrEqualTo(0L);
            NlpParameterizationService.StageData varsEv = (NlpParameterizationService.StageData) payloads.get(1);
            List<NlpParameterizationService.VariableInfo> sent = (List<NlpParameterizationService.VariableInfo>) varsEv.get("variables");
            assertThat(sent).extracting(NlpParameterizationService.VariableInfo::getName).containsExactly("custName", "pwd", "baseUrl");
            assertThat(sent.get(0).isValueIncluded()).isTrue();
            assertThat(sent.get(1).isValueIncluded()).isFalse();
            assertThat(sent.get(2).isValueIncluded()).isFalse();
            NlpParameterizationService.StageData ai = (NlpParameterizationService.StageData) payloads.get(3);
            List<NlpParameterizationService.Verdict> verdicts = (List<NlpParameterizationService.Verdict>) ai.get("verdicts");
            assertThat(verdicts).hasSize(1);
            assertThat(verdicts.get(0).isAccepted()).isTrue();
            assertThat(verdicts.get(0).getText()).isEqualTo("测试环境地址");
            assertThat(ai.get("error")).isNull();
        }

        @Test
        @DisplayName("校验 trace：每条 AI 映射都有采纳/丢弃与原因")
        void verdictReasons() {
            stubStream(null, "{\"mappings\":[" +
                    "{\"variable\":\"nope\",\"text\":\"张三\"}," +
                    "{\"variable\":\"baseUrl\",\"text\":\"不存在的片段\"}," +
                    "{\"variable\":\"baseUrl\",\"text\":\"http://a.com\"}," +
                    "{\"variable\":\"baseUrl\",\"text\":\"输入 张三\"}," +
                    "{\"variable\":\"baseUrl\",\"text\":\"打开\"}],\"disambiguate\":[{\"text\":\"zs\",\"variable\":\"nope\"}]}");
            List<Object> payloads = new ArrayList<>();
            service.proposeStreaming("打开 http://a.com，输入 张三，输入 zs",
                    vars("baseUrl", "http://a.com", "custName", "张三", "aUser", "zs", "bUser", "zs"),
                    (name, data) -> { if ("ai".equals(name)) payloads.add(data); });
            @SuppressWarnings("unchecked")
            List<NlpParameterizationService.Verdict> verdicts = (List<NlpParameterizationService.Verdict>) ((NlpParameterizationService.StageData) payloads.get(0)).get("verdicts");
            assertThat(verdicts).extracting(NlpParameterizationService.Verdict::getReason).containsExactly(
                    "变量不存在", "片段不在原文中", "片段等于变量值", "与精确匹配重叠", null, "候选变量不合法");
            assertThat(verdicts).extracting(NlpParameterizationService.Verdict::isAccepted).containsExactly(false, false, false, false, true, false);
        }

        @Test
        @DisplayName("AI 失败 → ai 事件带 error，精确匹配保留，proposal.aiSkipped 有原因")
        void aiFailure() {
            org.mockito.Mockito.doThrow(new IllegalStateException("AI request failed: HTTP 400"))
                    .when(aiClient).stream(anyString(), anyString(), any(), any());
            List<String> names = new ArrayList<>();
            List<Object> payloads = new ArrayList<>();
            NlpParameterizationService.Proposal p = service.proposeStreaming("输入 张三", vars("custName", "张三"),
                    (name, data) -> { names.add(name); payloads.add(data); });
            assertThat(names).containsExactly("exact", "variables", "ai");
            assertThat(p.getAiSkipped()).contains("HTTP 400");
            assertThat(p.getItems()).hasSize(1);
            assertThat((String) ((NlpParameterizationService.StageData) payloads.get(2)).get("error")).contains("HTTP 400");
        }

        @Test
        @DisplayName("没有变量时不调 AI，只发 exact")
        void noVariables() {
            List<String> names = new ArrayList<>();
            service.proposeStreaming("输入 abc", Map.of(), (name, data) -> names.add(name));
            assertThat(names).containsExactly("exact");
            verify(aiClient, never()).stream(anyString(), anyString(), any(), any());
        }
    }

    @Nested
    @DisplayName("apply")
    class Apply {

        @Test
        @DisplayName("仅勾选处替换；多处出现按序号")
        void selectedOnly() {
            NlpParameterizationService.ApplyResult r = service.apply("输入 test 再输入 test", null,
                    List.of(new ParameterizeSelection("account", "test", "exact", List.of(1))));
            assertThat(r.getNlp()).isEqualTo("输入 test 再输入 ${account}");
            assertThat(r.getNlpReplaced()).isEqualTo(1);
            assertThat(r.getYaml()).isNull();
        }

        @Test
        @DisplayName("YAML 同步：全部出现处替换")
        void yamlSync() {
            NlpParameterizationService.ApplyResult r = service.apply("输入 test", "- aiInput: 账号\n  value: test\n- aiAssert: 显示 test",
                    List.of(new ParameterizeSelection("account", "test", "exact", List.of(0))));
            assertThat(r.getYaml()).isEqualTo("- aiInput: 账号\n  value: ${account}\n- aiAssert: 显示 ${account}");
            assertThat(r.getYamlReplaced()).isEqualTo(2);
        }

        @Test
        @DisplayName("无勾选逐字节一致")
        void nothingSelected() {
            NlpParameterizationService.ApplyResult r = service.apply("输入 test", "value: test", List.of());
            assertThat(r.getNlp()).isEqualTo("输入 test");
            assertThat(r.getYaml()).isEqualTo("value: test");
            assertThat(r.getNlpReplaced()).isZero();
        }

        @Test
        @DisplayName("序号与 propose 对齐：勾选 propose 给出的全部序号 = 全部出现处替换")
        void alignedWithPropose() {
            String nlp = "输入 test111，输入 test，输入 test";
            NlpParameterizationService.Proposal p = service.propose(nlp, vars("account", "test"));
            List<Integer> idx = p.getItems().get(0).getOccurrences().stream().map(NlpParameterizationService.Occurrence::getIndex).collect(java.util.stream.Collectors.toList());
            NlpParameterizationService.ApplyResult r = service.apply(nlp, null,
                    List.of(new ParameterizeSelection("account", "test", "exact", idx)));
            assertThat(r.getNlp()).isEqualTo("输入 test111，输入 ${account}，输入 ${account}");
        }

        @Test
        @DisplayName("变量为嵌套路径（中文 + 数组下标）时正常替换")
        void nestedPathVariable() {
            NlpParameterizationService.ApplyResult r = service.apply("用例名称框输入00000000003", null,
                    List.of(new ParameterizeSelection("贷款[0].参贷人[1].手机号码", "00000000003", "exact", List.of(0))));
            assertThat(r.getNlp()).isEqualTo("用例名称框输入${贷款[0].参贷人[1].手机号码}");
            assertThat(r.getNlpReplaced()).isEqualTo(1);
        }

        @Test
        @DisplayName("semantic 不受字母数字边界限制；越界序号忽略；重叠选择取最长")
        void semanticAndOverlaps() {
            NlpParameterizationService.ApplyResult r = service.apply("打开 abc 页面",
                    null, List.of(new ParameterizeSelection("pageName", "abc", "semantic", List.of(0, 7))));
            assertThat(r.getNlp()).isEqualTo("打开 ${pageName} 页面");

            NlpParameterizationService.ApplyResult r2 = service.apply("打开 http://a.com/home", null, Arrays.asList(
                    new ParameterizeSelection("baseUrl", "http://a.com", "exact", List.of(0)),
                    new ParameterizeSelection("homeUrl", "http://a.com/home", "exact", List.of(0))));
            assertThat(r2.getNlp()).isEqualTo("打开 ${homeUrl}");
        }
    }
}
