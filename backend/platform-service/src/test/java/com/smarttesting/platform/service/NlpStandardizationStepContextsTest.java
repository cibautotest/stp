package com.smarttesting.platform.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/**
 * 带步骤上下文的 NLP 标准化：
 * 带 context 的行原样保护（不送模型拆句/合并），其余连续块照常标准化，完成后重算 context 行索引。
 */
@ExtendWith(MockitoExtension.class)
class NlpStandardizationStepContextsTest {

    @Mock
    private AiConfigService aiConfigService;

    @InjectMocks
    private NlpStandardizationService service;

    @Test
    @DisplayName("带 context 的行原样保留；其余块本地标准化拆出的新行使后续 context 索引后移")
    void protectsContextLinesAndRemapsIndexes() {
        when(aiConfigService.getCurrentConfig()).thenReturn(null);
        String nlp = "打开页面，然后等待加载\n点击那个很长的下拉框，选择目标选项\n点击查询";
        // 第 2 行（非空行序号 1）配置了上下文
        String contexts = "{\"1\":\"这是一个很长的下拉选项框，看不到目标选项时先向下滚动再匹配\"}";

        NlpStandardizationService.StandardizeResult result = service.standardizeWithContexts(nlp, contexts);

        // 第 1 行逗号拆成两行；第 2 行受保护原样不拆；第 3 行不变
        assertThat(result.getNlp().split("\\R")).containsExactly(
                "打开页面",
                "然后等待加载",
                "点击那个很长的下拉框，选择目标选项",
                "点击查询");
        // 原序号 1 的 context 迁移到新序号 2
        assertThat(result.getStepContexts())
                .isEqualTo("{\"2\":\"这是一个很长的下拉选项框，看不到目标选项时先向下滚动再匹配\"}");
    }

    @Test
    @DisplayName("没有 context 时退化为原 standardize 行为")
    void fallsBackWhenNoContexts() {
        when(aiConfigService.getCurrentConfig()).thenReturn(null);
        NlpStandardizationService.StandardizeResult result =
                service.standardizeWithContexts("点击登录，然后提交", null);
        assertThat(result.getNlp().split("\\R")).containsExactly("点击登录", "然后提交");
        assertThat(result.getStepContexts()).isEqualTo("{}");
    }

    @Test
    @DisplayName("全部行都带 context 时不调用模型，全部原样保留")
    void allContextLinesKept() {
        String nlp = "点击登录，然后提交\n批量填写：勾选[协议]";
        String contexts = "{\"0\":\"说明0\",\"1\":\"说明1\"}";

        NlpStandardizationService.StandardizeResult result = service.standardizeWithContexts(nlp, contexts);

        assertThat(result.getNlp().split("\\R")).containsExactly("点击登录，然后提交", "批量填写：勾选[协议]");
        assertThat(result.getStepContexts()).isEqualTo("{\"0\":\"说明0\",\"1\":\"说明1\"}");
        // 未读取 AI 配置（全部受保护，没有需要标准化的普通块）
        org.mockito.Mockito.verifyNoInteractions(aiConfigService);
    }
}
