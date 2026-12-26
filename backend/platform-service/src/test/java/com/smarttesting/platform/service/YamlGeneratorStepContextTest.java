package com.smarttesting.platform.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * YAML 生成提示词中的步骤上下文注入：
 * 无 context 时与旧提示词/用户消息完全一致；有 context 时按非空行号 1-based 追加补充说明。
 */
class YamlGeneratorStepContextTest {

    @Test
    @DisplayName("无 context：系统提示词与用户消息保持原样")
    void noContextKeepsOriginalPrompt() {
        String nlp = "打开首页\n点击查询";
        assertThat(YamlGeneratorService.buildSystemPrompt(null)).isEqualTo(YamlGeneratorService.YAML_SYSTEM_PROMPT);
        assertThat(YamlGeneratorService.buildSystemPrompt("{}")).isEqualTo(YamlGeneratorService.YAML_SYSTEM_PROMPT);
        assertThat(YamlGeneratorService.buildUserContent(nlp, null)).isEqualTo(nlp);
        assertThat(YamlGeneratorService.buildUserContent(nlp, "{}")).isEqualTo(nlp);
    }

    @Test
    @DisplayName("有 context：用户消息保留原 nlp 并追加 1-based 行号对应；系统提示词追加 context 规则")
    void contextAppendedToPrompt() {
        String nlp = "打开首页\n\n点击价格下拉框\n点击查询";
        String contexts = "{\"1\":\"很长的下拉框，看不到目标选项时向下滚动\"}";

        String system = YamlGeneratorService.buildSystemPrompt(contexts);
        assertThat(system).startsWith(YamlGeneratorService.YAML_SYSTEM_PROMPT);
        assertThat(system).contains("context 字段").contains("不能写进");

        String user = YamlGeneratorService.buildUserContent(nlp, contexts);
        assertThat(user).startsWith(nlp);
        assertThat(user).contains("- 第 2 行：[步骤上下文] 很长的下拉框，看不到目标选项时向下滚动");
        // 序号按非空行计算：非空行 0-based 1 对应第 2 行
        assertThat(user).doesNotContain("第 3 行");
    }
}
