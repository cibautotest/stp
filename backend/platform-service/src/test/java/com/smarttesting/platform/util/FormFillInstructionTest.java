package com.smarttesting.platform.util;

import com.smarttesting.platform.model.NlpOptimizeResult;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.groups.Tuple.tuple;

/**
 * 批量填写步骤描述（批量填写：输入[字段]=值；选择[字段]=值；勾选[字段]…）的解析与格式化。
 * 与执行引擎 form-fill.ts 的 parseFormFillInstruction / formatFormFillInstruction 保持同一套语法。
 */
class FormFillInstructionTest {

    @Test
    @DisplayName("识别以「批量填写：」开头的行")
    void recognizesPrefix() {
        assertThat(FormFillInstruction.isFormFill("批量填写：输入[姓名]=张三")).isTrue();
        assertThat(FormFillInstruction.isFormFill("  批量填写 : 输入[姓名]=张三")).isTrue();
        assertThat(FormFillInstruction.isFormFill("输入[姓名]=张三")).isFalse();
        assertThat(FormFillInstruction.isFormFill("在批量填写页面上点击保存")).isFalse();
        assertThat(FormFillInstruction.isFormFill(null)).isFalse();
    }

    @Test
    @DisplayName("解析五种动作；值里可以带冒号和等号；占位符原样保留")
    void parsesAllActionTypes() {
        List<NlpOptimizeResult.FormFillAction> actions = FormFillInstruction.parse(
                "批量填写：输入[姓名]=张三；选择[用户类型]=企业用户；勾选[协议]；取消勾选[通知]；单选[性别]=男");
        assertThat(actions).extracting("type", "field", "value").containsExactly(
                tuple("input", "姓名", "张三"),
                tuple("select", "用户类型", "企业用户"),
                tuple("check", "协议", ""),
                tuple("uncheck", "通知", ""),
                tuple("radio", "性别", "男"));
        assertThat(FormFillInstruction.parse("批量填写：输入[备注]=时间: 12:00=OK；输入[账号]=${客户.账号}"))
                .extracting("value").containsExactly("时间: 12:00=OK", "${客户.账号}");
    }

    @Test
    @DisplayName("格式不对时抛错并指出是哪一段")
    void rejectsMalformed() {
        assertThatThrownBy(() -> FormFillInstruction.parse("批量填写：输入[姓名]=张三；点击[保存]"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("点击[保存]");
        assertThatThrownBy(() -> FormFillInstruction.parse("批量填写："))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("为空");
        assertThatThrownBy(() -> FormFillInstruction.parse("填写姓名张三"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("normalizeLenient：模型漏写方括号 / 用逗号分隔 / 用英文等号也能解析，并输出规范格式")
    void normalizesLenient() {
        assertThat(FormFillInstruction.normalizeLenient("批量填写：输入姓名=张三；选择用户类型=企业用户；勾选协议"))
                .extracting("type", "field", "value").containsExactly(tuple("input", "姓名", "张三"), tuple("select", "用户类型", "企业用户"), tuple("check", "协议", ""));
        assertThat(FormFillInstruction.normalizeLenient("【动态】批量填写：输入[备注]=请选择类型，单选[性别]=女，勾选[协议]"))
                .extracting("type", "field", "value").containsExactly(tuple("input", "备注", "请选择类型"), tuple("radio", "性别", "女"), tuple("check", "协议", ""));
        assertThat(FormFillInstruction.normalizeLenient("批量填写：输入【姓名】＝张三；勾选 同意 协议"))
                .extracting("type", "field", "value").containsExactly(tuple("input", "姓名", "张三"), tuple("check", "同意 协议", ""));
        assertThat(FormFillInstruction.normalizeLenient("填写姓名张三")).isNull();
        assertThat(FormFillInstruction.normalizeLenient("批量填写：点击[保存]")).isNull();
        // 分不出字段和取值时不替模型猜：输入 / 选择 / 单选必须带等号
        assertThat(FormFillInstruction.normalizeLenient("批量填写：输入姓名张三；勾选协议")).isNull();
        assertThat(FormFillInstruction.normalizeLenient("批量填写：勾选同意协议后点击提交按钮")).isNull();
        // 取值里的逗号后面跟着动作词但不是另一个"字段=值"：不切开
        assertThat(FormFillInstruction.normalizeLenient("批量填写：输入[备注]=请选择,输入框置灰"))
                .extracting("value").containsExactly("请选择,输入框置灰");
    }

    @Test
    @DisplayName("normalizeLenient：字段名本身含「输入框 / 下拉框」这类界面名词时照样能解析（回归：曾整行回退原文）")
    void normalizesBareFieldWithUiNoun() {
        // 真实模型输出：漏了方括号，字段名是「用例名称框 / 用例编号输入框 / 测试指令（NLP）输入框 / 用例描述输入框」
        List<NlpOptimizeResult.FormFillAction> actions = FormFillInstruction.normalizeLenient(
                "批量填写：输入用例名称框=00000000003；输入用例编号输入框=TEST-MAIN-002；"
                        + "输入测试指令（NLP）输入框=跳转到百度；输入用例描述输入框=testtesttest");
        assertThat(actions).isNotNull();
        assertThat(actions).extracting("type", "field", "value").containsExactly(
                tuple("input", "用例名称框", "00000000003"),
                tuple("input", "用例编号输入框", "TEST-MAIN-002"),
                tuple("input", "测试指令（NLP）输入框", "跳转到百度"),
                tuple("input", "用例描述输入框", "testtesttest"));
        // 规范化后能被严格解析回来（执行引擎用同一套语法）
        String canonical = FormFillInstruction.format(actions);
        assertThat(canonical).isEqualTo("批量填写：输入[用例名称框]=00000000003；输入[用例编号输入框]=TEST-MAIN-002；"
                + "输入[测试指令（NLP）输入框]=跳转到百度；输入[用例描述输入框]=testtesttest");
        assertThat(FormFillInstruction.parse(canonical)).hasSize(4);
        // 「下拉框 / 文本框」同理
        assertThat(FormFillInstruction.normalizeLenient("批量填写：选择用户类型下拉框=企业用户；输入备注文本框=无"))
                .extracting("field").containsExactly("用户类型下拉框", "备注文本框");
    }

    @Test
    @DisplayName("normalizeLenient：分隔符丢了导致取值里塞进下一个动作时不猜（避免把两段内容填进同一个框）")
    void rejectsCrammedValue() {
        assertThat(FormFillInstruction.normalizeLenient("批量填写：输入姓名=张三输入年龄=18")).isNull();
        assertThat(FormFillInstruction.normalizeLenient("批量填写：输入备注=测试选择性别=男")).isNull();
    }

    @Test
    @DisplayName("严格解析：取值里又出现「动作[字段]」（逗号分隔的多个字段）→ 判为不合规，与引擎、前端一致")
    void strictParseRejectsActionsInsideValue() {
        assertThatThrownBy(() -> FormFillInstruction.parse("批量填写：输入[姓名]=张三,输入[手机号]=138"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("；");
        assertThat(FormFillInstruction.parse("批量填写：输入[备注]=请选择输入方式")).extracting("value").containsExactly("请选择输入方式");
    }

    @Test
    @DisplayName("format 与 parse 互逆")
    void roundTrips() {
        String text = "批量填写：输入[姓名]=张三；勾选[协议]；单选[性别]=女";
        assertThat(FormFillInstruction.format(FormFillInstruction.parse(text))).isEqualTo(text);
        assertThat(FormFillInstruction.format(List.of())).isEqualTo("批量填写：");
    }

    @Test
    @DisplayName("程序加的【动态】/[动态] 前缀不影响识别和解析")
    void toleratesDynamicPrefix() {
        assertThat(FormFillInstruction.isFormFill("【动态】批量填写：输入[验证码]=1234")).isTrue();
        assertThat(FormFillInstruction.isFormFill("[动态] 批量填写：输入[验证码]=1234")).isTrue();
        assertThat(FormFillInstruction.parse("【动态】批量填写：输入[验证码]=1234"))
                .extracting("type", "field", "value").containsExactly(tuple("input", "验证码", "1234"));
    }
}
