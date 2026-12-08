package com.smarttesting.platform.service;

import com.smarttesting.platform.entity.TestCase;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 变量引用索引：解析用例文本里的 ${路径}，去重、保序、跳过转义。
 * 引用只与叶子路径有关，与环境无关（SIT / UAT 的同名路径共享同一份统计）。
 */
class TestCaseVariableRefsTest {

    private static TestCase tc(String nlp, String yaml, String script, String url) {
        TestCase t = new TestCase();
        t.setNlp(nlp);
        t.setYamlFlow(yaml);
        t.setScript(script);
        t.setUrl(url);
        return t;
    }

    @Test
    @DisplayName("四个字段合并、去重、保持出现顺序")
    void mergeFields() {
        TestCase t = tc(
                "输入 ${a.b.c} 与 ${baseUrl}",
                "flow:\n  - aiInput: ${a.b.c}",
                "await stp.fill('#x', '${orderNo}')",
                "${baseUrl}/order");
        assertThat(TestCaseService.computeVariableRefs(t))
                .isEqualTo("a.b.c\nbaseUrl\norderNo");
    }

    @Test
    @DisplayName("$${...} 转义不计入（宽扫描只跳过转义，非法路径由解析侧报原因）")
    void skipEscaped() {
        assertThat(TestCaseService.computeVariableRefs(tc("字面量 $${a.b} 与 ${x}", null, null, null)))
                .isEqualTo("x");
    }

    @Test
    @DisplayName("录制脚本整行注释里的 ${name} 不是引用，不计入")
    void skipScriptLineComments() {
        String script = "// 脚本中的 ${name} 为用例参数占位符\nawait stp.fill(page, [], \"${query}\");";
        assertThat(TestCaseService.computeVariableRefs(tc(null, null, script, null))).isEqualTo("query");
    }

    @Test
    @DisplayName("无占位符返回 null")
    void none() {
        assertThat(TestCaseService.computeVariableRefs(tc("没有变量", "", null, null))).isNull();
        assertThat(TestCaseService.computeVariableRefs(null)).isNull();
    }

    @Test
    @DisplayName("数组下标路径按原样保留（引用只与路径有关）")
    void arrayPaths() {
        TestCase t = tc("输入 ${贷款[1].主贷人.姓名}", null, null, null);
        assertThat(TestCaseService.computeVariableRefs(t)).isEqualTo("贷款[1].主贷人.姓名");
    }

    @Test
    @DisplayName("refreshVariableRefs 写回实体字段")
    void refreshWritesField() {
        TestCase t = tc("${x}", null, null, null);
        new TestCaseService().refreshVariableRefs(t);
        assertThat(t.getVariableRefs()).isEqualTo("x");
    }
}
