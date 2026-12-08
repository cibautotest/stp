package com.smarttesting.platform.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 「批量填写：…」行是程序生成的固定语法（执行引擎按原文解析），标准化时必须原样保留
 */
@ExtendWith(MockitoExtension.class)
class NlpStandardizationFormFillTest {

    @Mock
    private AiConfigService aiConfigService;

    @InjectMocks
    private NlpStandardizationService service;

    @Test
    @DisplayName("批量填写行原样保留（含 ${分组.变量} 占位符），其余步骤照常标准化")
    void formFillLineKeptVerbatim() {
        when(aiConfigService.getCurrentConfig()).thenReturn(null);
        String nlp = "打开客户录入页面\n批量填写：输入[客户名称]=${customer_page.客户名称}；勾选[同意协议]；单选[性别]=${customer_page.性别}\n点击提交按钮";

        String result = service.standardize(nlp);

        assertThat(result.split("\\R"))
                .containsExactly(
                        "打开客户录入页面",
                        "批量填写：输入[客户名称]=${customer_page.客户名称}；勾选[同意协议]；单选[性别]=${customer_page.性别}",
                        "点击提交按钮");
    }

    @Test
    @DisplayName("整段都是批量填写行时不调用模型，多行全部保留")
    void onlyFormFillLines() {
        // 不 stub getCurrentConfig：这一分支不应读取 AI 配置，下面用 verify 确认
        String nlp = "批量填写：输入[姓名]=张三\n批量填写：选择[类型]=个人";

        String result = service.standardize(nlp);

        verify(aiConfigService, never()).getCurrentConfig();
        assertThat(result.split("\\R")).containsExactly("批量填写：输入[姓名]=张三", "批量填写：选择[类型]=个人");
    }
}
