package com.smarttesting.platform.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 占位符扫描单测（纯函数，宽松识别）。
 * 用例与 execute-service/src/tests/placeholder.test.ts、frontend/src/utils/placeholder.test.ts 逐条对应，
 * 任一侧新增用例必须同步另一侧。
 */
class PlaceholderScannerTest {

    @Test
    @DisplayName("基本占位：识别 ${路径}")
    void basic() {
        assertThat(PlaceholderScanner.names("输入 ${custName} 再输入 ${orderId}")).containsExactly("custName", "orderId");
        assertThat(PlaceholderScanner.containsPlaceholder("输入 ${custName}")).isTrue();
    }

    @Test
    @DisplayName("嵌套路径与数组下标")
    void nestedPath() {
        assertThat(PlaceholderScanner.names("输入 ${贷款[0].主贷人.姓名}")).containsExactly("贷款[0].主贷人.姓名");
        assertThat(PlaceholderScanner.names("输入 ${贷款[10].贷款期限（月）}")).containsExactly("贷款[10].贷款期限（月）");
    }

    @Test
    @DisplayName("$${路径} 为转义，不计入占位符")
    void escape() {
        assertThat(PlaceholderScanner.names("输入 $${custName}")).isEmpty();
        assertThat(PlaceholderScanner.containsPlaceholder("输入 $${贷款[0].贷款编号}")).isFalse();
    }

    @Test
    @DisplayName("空内容 / 未闭合的 ${ 不识别")
    void malformed() {
        assertThat(PlaceholderScanner.names("${} $ ${")).isEmpty();
        assertThat(PlaceholderScanner.containsPlaceholder("${}")).isFalse();
    }

    @Test
    @DisplayName("语法非法的路径仍被识别（交给 VariablePath 报原因）")
    void invalidPathStillScanned() {
        assertThat(PlaceholderScanner.names("${贷款[01].贷款编号}")).containsExactly("贷款[01].贷款编号");
        assertThat(VariablePath.invalidReason("贷款[01].贷款编号")).isNotNull();
    }

    @Test
    @DisplayName("转义后紧跟占位符：只识别未转义的一个")
    void escapeThenPlaceholder() {
        assertThat(PlaceholderScanner.names("$${a} 和 ${b}")).containsExactly("b");
    }

    @Test
    @DisplayName("三个 / 四个 $ 时按转义处理")
    void multiDollar() {
        assertThat(PlaceholderScanner.names("$$$${a}")).isEmpty();
        assertThat(PlaceholderScanner.names("$$${a}")).isEmpty();
    }

    @Test
    @DisplayName("内容超过 500 字符不识别（避免病态输入）")
    void tooLongContent() {
        assertThat(PlaceholderScanner.names("${" + "a".repeat(500) + "}")).hasSize(1);
        assertThat(PlaceholderScanner.names("${" + "a".repeat(501) + "}")).isEmpty();
    }

    @Test
    @DisplayName("路径去重且保持首次出现顺序")
    void distinctOrdered() {
        assertThat(PlaceholderScanner.names("${b} ${a} ${b}")).containsExactly("b", "a");
    }

    @Test
    @DisplayName("null / 空文本安全")
    void nullSafe() {
        assertThat(PlaceholderScanner.names(null)).isEmpty();
        assertThat(PlaceholderScanner.containsPlaceholder(null)).isFalse();
        assertThat(PlaceholderScanner.containsPlaceholder("")).isFalse();
    }

    @Test
    @DisplayName("整行注释：stripLineComments 去掉以 // 开头的整行（录制脚本头部的说明文字），不动字符串里的 //")
    void stripLineComments() {
        String script = String.join("\n",
                "//       脚本中的 ${name} 为用例参数占位符",
                "await stp.goto(page, \"https://x.com/${id}\");",
                "  // 缩进的整行注释 ${commented}",
                "await stp.fill(page, [], \"${query}\"); // 行尾注释 ${tail} 保留");
        assertThat(PlaceholderScanner.names(PlaceholderScanner.stripLineComments(script)))
                .containsExactly("id", "query", "tail");
        assertThat(PlaceholderScanner.stripLineComments(null)).isEmpty();
        assertThat(PlaceholderScanner.stripLineComments("// 只有注释")).isEmpty();
    }

    @Test
    @DisplayName("切分 token：普通文本 / 转义 / 占位符")
    void tokenize() {
        List<PlaceholderScanner.Token> tokens = PlaceholderScanner.tokenize("A $${x} B ${y} C");
        assertThat(tokens).extracting(PlaceholderScanner.Token::getType).containsExactly(
                PlaceholderScanner.TokenType.TEXT, PlaceholderScanner.TokenType.ESCAPE,
                PlaceholderScanner.TokenType.TEXT, PlaceholderScanner.TokenType.PLACEHOLDER,
                PlaceholderScanner.TokenType.TEXT);
        assertThat(tokens.get(1).getName()).isEqualTo("x");
        assertThat(tokens.get(3).getName()).isEqualTo("y");
    }
}
