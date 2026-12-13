package com.smarttesting.platform.service;

import com.smarttesting.platform.entity.Environment;
import com.smarttesting.platform.model.ParameterizeSelection;
import com.smarttesting.platform.service.NlpParameterizationService.Item;
import com.smarttesting.platform.service.NlpParameterizationService.Proposal;
import com.smarttesting.platform.service.NlpParameterizationService.RankedOption;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 智能参数化接入用例变量（openspec/changes/case-variables design D5）：
 * 变量名带来源前缀；同一路径两边都有时必须由用户选择。
 */
class NlpParameterizationCaseVariableTest {

    private final NlpParameterizationService service = new NlpParameterizationService();

    private static Environment env(String variables) {
        Environment e = new Environment();
        e.setId("e1");
        e.setName("UAT");
        e.setVariables(variables);
        return e;
    }

    @Test
    @DisplayName("候选变量名带来源前缀：环境变量 env.，用例变量 case.，用例变量在前")
    void qualifiedNames() {
        Proposal p = service.localPropose("输入 1001 和张三",
                env("{\"客户.姓名\":\"张三\",\"baseUrl\":\"http://uat\"}"),
                "{\"订单.编号\":\"1001\",\"客户.姓名\":\"张三\"}");
        assertThat(p.getItems()).extracting(Item::getText).containsExactly("1001", "张三");
        assertThat(p.getItems().get(0).getVariable()).isEqualTo("case.订单.编号");
        Item name = p.getItems().get(1);
        assertThat(name.isRequireChoice()).isTrue();
        assertThat(name.getVariable()).isNull();
        assertThat(name.getCandidates()).containsExactly("case.客户.姓名", "env.客户.姓名");
    }

    @Test
    @DisplayName("同一路径只有一边有时直接选中，不要求选择")
    void singleSourceNoChoice() {
        Proposal p = service.localPropose("输入 lisi 和 1001",
                env("{\"柜员\":\"lisi\"}"), "{\"订单.编号\":\"1001\"}");
        assertThat(p.getItems()).allMatch(i -> !i.isRequireChoice());
        assertThat(p.getItems()).extracting(Item::getVariable)
                .containsExactlyInAnyOrder("env.柜员", "case.订单.编号");
    }

    @Test
    @DisplayName("路径不同但值相同：沿用同值多候选，不要求选择，默认按规则兜底")
    void differentPathsSameValue() {
        Proposal p = service.localPropose("输入张三", env("{\"客户.姓名\":\"张三\"}"), "{\"借款人\":\"张三\"}");
        Item item = p.getItems().get(0);
        assertThat(item.isRequireChoice()).isFalse();
        assertThat(item.getCandidates()).containsExactlyInAnyOrder("case.借款人", "env.客户.姓名");
        assertThat(item.getVariable()).isIn("case.借款人", "env.客户.姓名");
    }

    @Test
    @DisplayName("rankOptions：待选择条目把两边候选都列为可选项")
    void rankOptionsForChoice() {
        Proposal p = service.localPropose("输入张三", env("{\"客户.姓名\":\"张三\"}"), "{\"客户.姓名\":\"张三\"}");
        Item item = p.getItems().get(0);
        List<RankedOption> options = NlpParameterizationService.rankOptions(item,
                Map.of("case.客户.姓名", "张三", "env.客户.姓名", "张三"));
        assertThat(options).extracting(RankedOption::getVariable)
                .containsExactly("case.客户.姓名", "env.客户.姓名");
    }

    @Test
    @DisplayName("apply：未选择来源的条目不替换；选择后按选择替换")
    void applyRespectsChoice() {
        String nlp = "输入张三";
        Map<String, String> vars = NlpParameterizationService.qualifiedVars(
                env("{\"客户.姓名\":\"张三\"}"), "{\"客户.姓名\":\"张三\"}");
        Proposal p = service.localPropose(nlp, vars);

        ParameterizeSelection blank = new ParameterizeSelection();
        blank.setText("张三");
        String unchanged = service.apply(nlp, null, List.of(blank)).getNlp();
        assertThat(unchanged).isEqualTo("输入张三");

        List<Integer> occurrences = new ArrayList<>();
        for (NlpParameterizationService.Occurrence occ : p.getItems().get(0).getOccurrences()) {
            occurrences.add(occ.getIndex());
        }
        ParameterizeSelection chosen = new ParameterizeSelection();
        chosen.setText("张三");
        chosen.setOccurrences(occurrences);
        chosen.setVariable("env.客户.姓名");
        assertThat(service.apply(nlp, null, List.of(chosen)).getNlp()).isEqualTo("输入${env.客户.姓名}");

        ParameterizeSelection chosenCase = new ParameterizeSelection();
        chosenCase.setText("张三");
        chosenCase.setOccurrences(occurrences);
        chosenCase.setVariable("case.客户.姓名");
        assertThat(service.apply(nlp, null, List.of(chosenCase)).getNlp()).isEqualTo("输入${case.客户.姓名}");
    }

    @Test
    @DisplayName("辅助方法：跨来源同路径判定、顶层名查重、省略前缀时按唯一来源补全")
    void helpers() {
        assertThat(NlpParameterizationService.hasCrossSourceDuplicate(
                List.of("case.P", "env.P", "env.Q"))).isTrue();
        assertThat(NlpParameterizationService.hasCrossSourceDuplicate(List.of("case.P", "env.Q"))).isFalse();
        assertThat(NlpParameterizationService.hasCrossSourceDuplicate(List.of("env.P"))).isFalse();

        Map<String, String> vars = Map.of("env.a.b", "1", "case.c", "2");
        assertThat(NlpParameterizationService.isTopLevelName("a", vars)).isTrue();
        assertThat(NlpParameterizationService.isTopLevelName("c", vars)).isTrue();
        assertThat(NlpParameterizationService.isTopLevelName("b", vars)).isFalse();

        assertThat(NlpParameterizationService.qualifyIfUnambiguous("c", vars)).isEqualTo("case.c");
        assertThat(NlpParameterizationService.qualifyIfUnambiguous("a.b", vars)).isEqualTo("env.a.b");
        assertThat(NlpParameterizationService.qualifyIfUnambiguous("zzz", vars)).isEqualTo("zzz");
    }

    @Test
    @DisplayName("来源标签")
    void sourceLabel() {
        assertThat(NlpParameterizationService.sourceLabelOf("case.订单.编号")).isEqualTo("用例变量");
        assertThat(NlpParameterizationService.sourceLabelOf("env.baseUrl")).isEqualTo("环境变量");
    }

    @Test
    @DisplayName("无用例变量时，环境变量的候选带 env. 前缀")
    void envOnly() {
        Proposal p = service.localPropose("输入张三", env("{\"客户.姓名\":\"张三\"}"), null);
        assertThat(p.getItems().get(0).getVariable()).isEqualTo("env.客户.姓名");
        assertThat(p.getItems()).hasSize(1);
    }
}
