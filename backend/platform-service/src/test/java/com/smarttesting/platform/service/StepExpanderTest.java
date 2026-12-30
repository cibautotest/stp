package com.smarttesting.platform.service;

import com.smarttesting.platform.entity.StepGroup;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

/**
 * 步骤编译期展开器单测：group 内联、ref 资产内联+实参绑定、环检测、深度上限、来源标注。
 */
@SuppressWarnings("unchecked")
@ExtendWith(MockitoExtension.class)
class StepExpanderTest {

    @Mock private StepGroupService stepGroupService;
    @InjectMocks private StepExpander expander;

    private static StepGroup asset(String id, String name, int version, String steps) {
        StepGroup g = new StepGroup();
        g.setId(id);
        g.setName(name);
        g.setVersion(version);
        g.setSteps(steps);
        return g;
    }

    @Test
    @DisplayName("平铺步骤原样返回")
    void flatSteps() {
        String steps = "[{\"id\":\"s1\",\"type\":\"act\",\"params\":{\"text\":\"打开首页\"}}]";
        List<Map<String, Object>> flat = expander.expand(steps);
        assertThat(flat).hasSize(1);
        assertThat(flat.get(0).get("type")).isEqualTo("act");
    }

    @Test
    @DisplayName("group 内联子步：id 命名空间 childId@groupId，来源 source.group")
    void groupExpansion() {
        String steps = "[{\"id\":\"g1\",\"type\":\"group\",\"name\":\"提交并等待\",\"steps\":["
                + "{\"id\":\"c1\",\"type\":\"tap\",\"params\":{\"locate\":\"提交\"}},"
                + "{\"id\":\"c2\",\"type\":\"waitFor\",\"params\":{\"condition\":\"加载完成\"}}]}]";
        List<Map<String, Object>> flat = expander.expand(steps);
        assertThat(flat).hasSize(2);
        assertThat(flat.get(0).get("id")).isEqualTo("c1@g1");
        assertThat(flat.get(0).get("type")).isEqualTo("tap");
        assertThat((Map<String, Object>) flat.get(0).get("source")).containsEntry("group", "提交并等待");
    }

    @Test
    @DisplayName("ref 内联资产步骤：${arg.P} 用实参绑定替换，来源 source.asset+version")
    void refExpansionWithBinding() {
        when(stepGroupService.getById("a1")).thenReturn(asset("a1", "填写转账表单", 3,
                "[{\"id\":\"f1\",\"type\":\"input\",\"params\":{\"locate\":\"收款人账号\",\"value\":\"${arg.payee}\"}}]"));
        String steps = "[{\"id\":\"r1\",\"type\":\"ref\",\"params\":{\"assetId\":\"a1\",\"bindings\":{\"payee\":\"${case.payeeAccount}\"}}}]";
        List<Map<String, Object>> flat = expander.expand(steps);
        assertThat(flat).hasSize(1);
        assertThat(flat.get(0).get("id")).isEqualTo("f1@r1");
        assertThat((Map<String, Object>) flat.get(0).get("params")).containsEntry("value", "${case.payeeAccount}");
        Map<String, Object> source = (Map<String, Object>) flat.get(0).get("source");
        assertThat(source).containsEntry("asset", "填写转账表单");
        assertThat(source).containsEntry("version", 3);
    }

    @Test
    @DisplayName("循环引用检测：ref 资产链回到自身抛异常")
    void cycleDetection() {
        when(stepGroupService.getById("a1")).thenReturn(asset("a1", "自引用", 1,
                "[{\"id\":\"r\",\"type\":\"ref\",\"params\":{\"assetId\":\"a1\"}}]"));
        String steps = "[{\"id\":\"r1\",\"type\":\"ref\",\"params\":{\"assetId\":\"a1\"}}]";
        assertThatThrownBy(() -> expander.expand(steps))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("循环引用");
    }

    @Test
    @DisplayName("深度上限：嵌套 group 超过 5 层抛异常")
    void depthLimit() {
        // 6 层嵌套 group（depth 0..6 > MAX_DEPTH=5）
        StringBuilder inner = new StringBuilder("{\"id\":\"leaf\",\"type\":\"act\",\"params\":{\"text\":\"x\"}}");
        for (int i = 0; i < 6; i++) {
            inner = new StringBuilder("{\"id\":\"g" + i + "\",\"type\":\"group\",\"name\":\"g\",\"steps\":[" + inner + "]}");
        }
        String steps = "[" + inner + "]";
        assertThatThrownBy(() -> expander.expand(steps))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("最大深度");
    }

    @Test
    @DisplayName("ref 资产不存在抛异常")
    void missingAsset() {
        when(stepGroupService.getById("nope")).thenReturn(null);
        String steps = "[{\"id\":\"r1\",\"type\":\"ref\",\"params\":{\"assetId\":\"nope\"}}]";
        assertThatThrownBy(() -> expander.expand(steps))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("不存在");
    }

    @Test
    @DisplayName("ref 出参绑定：asset.outputs + outBindings 把提取步 output 重写为调用方 runtime 变量")
    void outBindingsRewrite() {
        StepGroup a = asset("a1", "提取流水号", 1,
                "[{\"id\":\"q1\",\"type\":\"query\",\"output\":\"runtime.txnId\",\"params\":{\"demand\":\"提取流水号\"}}]");
        a.setOutputs("[{\"name\":\"txnId\",\"from\":\"runtime.txnId\"}]");
        when(stepGroupService.getById("a1")).thenReturn(a);
        String steps = "[{\"id\":\"r1\",\"type\":\"ref\",\"params\":{\"assetId\":\"a1\",\"outBindings\":{\"txnId\":\"runtime.caseTxn\"}}}]";
        List<Map<String, Object>> flat = expander.expand(steps);
        assertThat(flat).hasSize(1);
        assertThat(flat.get(0).get("output")).isEqualTo("runtime.caseTxn");
    }
}