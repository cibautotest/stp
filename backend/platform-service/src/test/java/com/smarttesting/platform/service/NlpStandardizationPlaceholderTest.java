package com.smarttesting.platform.service;

import com.smarttesting.platform.util.PlaceholderScanner;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * NLP 标准化本地降级路径不得拆分 / 改写占位符；AI 路径的提示词需包含占位符保留约束。
 */
class NlpStandardizationPlaceholderTest {

    private final NlpStandardizationService service = new NlpStandardizationService();

    @Test
    @DisplayName("本地降级：按逗号拆行后每行占位符完整保留")
    void localKeepsPlaceholders() {
        String out = service.markDynamicLocally("打开 ${baseUrl} 然后输入 ${custName}");
        assertThat(out).isEqualTo("打开 ${baseUrl} 然后输入 ${custName}");
        assertThat(PlaceholderScanner.names(out)).containsExactly("baseUrl", "custName");

        String split = service.markDynamicLocally("打开 ${baseUrl}/order，输入 ${custName}；点击登录");
        assertThat(split.split("\n")).containsExactly("打开 ${baseUrl}/order", "输入 ${custName}", "点击登录");
    }

    @Test
    @DisplayName("本地降级：非标准的上传写法也改成「上传文件 <路径> 到<控件>」")
    void localNormalizesUpload() {
        String out = service.markDynamicLocally("选择文件 C:\\test\\demo.pdf 并点击上传按钮，点击提交");
        assertThat(out.split("\n")).containsExactly("上传文件 C:\\test\\demo.pdf 到上传按钮", "点击提交");
        // 路径里的占位符原样保留
        assertThat(service.markDynamicLocally("把 ${uploadFile} 上传到附件区"))
                .isEqualTo("上传文件 ${uploadFile} 到附件区");
    }

    @Test
    @DisplayName("本地降级：含动态标签的行整行保留，占位符不受影响")
    void dynamicTagWithPlaceholder() {
        // 既有行为：带【动态】标签的行不再按逗号拆分，整行原样保留
        String out = service.markDynamicLocally("输入【动态】短信验证码，密码 ${adminPwd}");
        assertThat(out).isEqualTo("输入【动态】短信验证码，密码 ${adminPwd}");
        assertThat(PlaceholderScanner.names(out)).containsExactly("adminPwd");
    }

    @Test
    @DisplayName("含显式动态标签的输入不调 AI，占位符原样保留")
    void taggedInputSkipsAi() {
        // service 未注入 aiConfigService，若走到 AI 路径会 NPE；通过即证明走了本地路径
        String out = service.standardize("打开 ${baseUrl}/order，输入【动态】短信验证码");
        assertThat(out).isEqualTo("打开 ${baseUrl}/order，输入【动态】短信验证码");
    }

    @Test
    @DisplayName("生成 YAML 的系统提示词包含占位符保留规则")
    void yamlPromptContainsPlaceholderRule() {
        assertThat(YamlGeneratorService.YAML_SYSTEM_PROMPT)
                .contains("${name}")
                .contains("原样保留")
                .contains("不要因其添加 cacheable: false");
    }
}
