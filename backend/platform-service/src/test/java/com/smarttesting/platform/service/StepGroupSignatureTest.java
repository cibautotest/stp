package com.smarttesting.platform.service;

import com.smarttesting.platform.util.Steps;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 步骤组入参签名与引用扫描单测（纯逻辑）。
 */
class StepGroupSignatureTest {

    @Test
    @DisplayName("必填且无默认值的入参名提取；有默认值/非必填不计入")
    void requiredParamNames() {
        String params = "["
                + "{\"name\":\"payee\",\"type\":\"string\",\"required\":true,\"def\":\"\"},"
                + "{\"name\":\"amount\",\"type\":\"number\",\"required\":true,\"def\":\"100\"},"
                + "{\"name\":\"memo\",\"type\":\"string\",\"required\":false},"
                + "{\"name\":\"note\",\"type\":\"string\",\"required\":true}"
                + "]";
        assertThat(StepGroupService.requiredParamNames(params)).containsExactly("payee", "note");
        assertThat(StepGroupService.requiredParamNames(null)).isEmpty();
        assertThat(StepGroupService.requiredParamNames("bad-json")).isEmpty();
    }

    @Test
    @DisplayName("递归收集 ref 资产 ID（含 group 子步）")
    void referencedAssetIds() {
        String steps = "["
                + "{\"id\":\"r1\",\"type\":\"ref\",\"params\":{\"assetId\":\"a1\"}},"
                + "{\"id\":\"g1\",\"type\":\"group\",\"name\":\"g\",\"steps\":["
                + "{\"id\":\"r2\",\"type\":\"ref\",\"params\":{\"assetId\":\"a2\"}}]}]";
        assertThat(Steps.referencedAssetIds(steps)).containsExactly("a1", "a2");
    }

    @Test
    @DisplayName("提取指定资产的 ref 实参绑定")
    void refBindingsForAsset() {
        String steps = "[{\"id\":\"r1\",\"type\":\"ref\",\"params\":{\"assetId\":\"a1\",\"bindings\":{\"payee\":\"6222\"}}}]";
        List<Map<String, Object>> bindings = Steps.refBindingsForAsset(steps, "a1");
        assertThat(bindings).hasSize(1);
        assertThat(bindings.get(0)).containsEntry("payee", "6222");
        assertThat(Steps.refBindingsForAsset(steps, "other")).isEmpty();
    }
}