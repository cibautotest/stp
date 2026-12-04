package com.smarttesting.platform.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 变量路径工具单测（纯函数）。样例与 frontend/src/utils/variableTree.test.ts 对应。
 */
class VariablePathTest {

    private static Map<String, Object> loan() {
        Map<String, Object> holder = new LinkedHashMap<>();
        holder.put("姓名", "444");
        Map<String, Object> first = new LinkedHashMap<>();
        first.put("贷款编号", "1212");
        first.put("贷款金额", 2222);
        first.put("贷款期限（月）", "3333");
        first.put("主贷人", holder);
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("贷款", List.of(first));
        root.put("baseUrl", "http://uat");
        return root;
    }

    @Test
    @DisplayName("路径合法：中文 key、全角括号、数组下标")
    void validPaths() {
        assertThat(VariablePath.invalidReason("custName")).isNull();
        assertThat(VariablePath.invalidReason("贷款[0].主贷人.姓名")).isNull();
        assertThat(VariablePath.invalidReason("贷款[10].贷款期限（月）")).isNull();
        assertThat(VariablePath.invalidReason("a b")).isNull();
    }

    @Test
    @DisplayName("路径非法：空段、前导零、负数、禁字符、超长")
    void invalidPaths() {
        assertThat(VariablePath.invalidReason("")).contains("不能为空");
        assertThat(VariablePath.invalidReason("a..b")).contains("空段");
        assertThat(VariablePath.invalidReason("a.")).contains("结尾");
        assertThat(VariablePath.invalidReason("[0].a")).contains("变量名开头");
        assertThat(VariablePath.invalidReason("贷款[01].x")).contains("前导零");
        assertThat(VariablePath.invalidReason("贷款[-1].x")).contains("必须是数字");
        assertThat(VariablePath.invalidReason("贷款[0")).contains("缺少 ']'");
        assertThat(VariablePath.invalidReason("a.b(c)")).contains("不能包含字符");
        assertThat(VariablePath.invalidReason("a".repeat(101))).contains("长度");
        assertThat(VariablePath.invalidReason("a".repeat(200) + "x")).contains("长度");
    }

    @Test
    @DisplayName("key 字符集：中文 / 空格 / 全角括号允许，半角括号 / 引号 / 反引号 / 点 / $ 禁止")
    void keyCharset() {
        assertThat(VariablePath.keyInvalidReason("贷款期限（月）")).isNull();
        assertThat(VariablePath.keyInvalidReason("主 贷 人")).isNull();
        assertThat(VariablePath.keyInvalidReason("贷款(月)")).isNotNull();
        assertThat(VariablePath.keyInvalidReason("a\"b")).isNotNull();
        assertThat(VariablePath.keyInvalidReason("a`b")).isNotNull();
        assertThat(VariablePath.keyInvalidReason("a$b")).isNotNull();
        assertThat(VariablePath.keyInvalidReason("  ")).isNotNull();
    }

    @Test
    @DisplayName("解析路径为段列表：key 与下标交替")
    void parseSegments() {
        assertThat(VariablePath.parse("贷款[1].主贷人.姓名")).containsExactly("贷款", 1, "主贷人", "姓名");
        assertThat(VariablePath.parse("a[0][1]")).containsExactly("a", 0, 1);
    }

    @Test
    @DisplayName("扁平化：嵌套对象展开为路径，数字转字符串，null / 空容器不产生条目")
    void flatten() {
        Map<String, Object> root = loan();
        root.put("empty", Map.of());
        root.put("nil", null);
        Map<String, String> flat = VariablePath.flatten(root);
        assertThat(flat)
                .containsEntry("baseUrl", "http://uat")
                .containsEntry("贷款[0].贷款编号", "1212")
                .containsEntry("贷款[0].贷款金额", "2222")
                .containsEntry("贷款[0].贷款期限（月）", "3333")
                .containsEntry("贷款[0].主贷人.姓名", "444")
                .doesNotContainKey("empty")
                .doesNotContainKey("nil");
    }

    @Test
    @DisplayName("按路径取值：叶子命中，非叶子 / 越界 / 不存在返回 null")
    void valueAt() {
        Map<String, Object> root = loan();
        assertThat(VariablePath.valueAt(root, "贷款[0].主贷人.姓名")).isEqualTo("444");
        assertThat(VariablePath.valueAt(root, "贷款[0].主贷人")).isNull();
        assertThat(VariablePath.valueAt(root, "贷款[5].贷款编号")).isNull();
        assertThat(VariablePath.valueAt(root, "nope")).isNull();
    }

    @Test
    @DisplayName("结构校验：顶层必须是对象")
    void mustBeObject() {
        assertThatThrownBy(() -> VariablePath.validate(List.of(1, 2)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("JSON 对象");
    }

    @Test
    @DisplayName("结构校验：数组长度与叶子数量上限")
    void limits() {
        Map<String, Object> big = new LinkedHashMap<>();
        List<Object> list = new java.util.ArrayList<>();
        for (int i = 0; i <= VariablePath.MAX_ARRAY_LENGTH; i++) list.add(i);
        big.put("arr", list);
        assertThatThrownBy(() -> VariablePath.validate(big)).hasMessageContaining("数组长度");

        Map<String, Object> many = new LinkedHashMap<>();
        for (int i = 0; i <= VariablePath.MAX_LEAVES; i++) many.put("k" + i, "v");
        assertThatThrownBy(() -> VariablePath.validate(many)).hasMessageContaining("叶子节点");
    }

    @Test
    @DisplayName("结构校验：单值长度上限")
    void valueLength() {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("long", "x".repeat(VariablePath.MAX_VALUE_LENGTH + 1));
        assertThatThrownBy(() -> VariablePath.validate(root)).hasMessageContaining("值长度");
    }

    @Test
    @DisplayName("模式：下标泛化为 [*]，折叠只保留第 1 组")
    void patternsAndFold() {
        Map<String, String> flat = new LinkedHashMap<>();
        flat.put("贷款[0].贷款编号", "1212");
        flat.put("贷款[1].贷款编号", "8888");
        flat.put("贷款[0].明细[0].金额", "1");
        flat.put("贷款[1].明细[0].金额", "2");

        assertThat(VariablePath.patternOf("贷款[1].主贷人.姓名")).isEqualTo("贷款[*].主贷人.姓名");
        assertThat(VariablePath.patternsOf(VariablePath.foldArrays(flat)))
                .containsExactly("贷款[*].贷款编号", "贷款[*].明细[*].金额");
        assertThat(VariablePath.foldArrays(flat))
                .containsOnlyKeys("贷款[0].贷款编号", "贷款[0].明细[0].金额");
        assertThat(VariablePath.matchesPattern("贷款[3].贷款编号",
                VariablePath.patternsOf(VariablePath.foldArrays(flat)))).isTrue();
        assertThat(VariablePath.matchesPattern("贷款[0].未知",
                VariablePath.patternsOf(VariablePath.foldArrays(flat)))).isFalse();
    }
    @Test
    @DisplayName("归一化：标量叶子统一转字符串，null → \"null\"，空容器保持")
    void normalize() {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("n", 2222);
        root.put("b", true);
        root.put("z", null);
        Map<String, Object> inner = new LinkedHashMap<>();
        inner.put("amount", 1.5);
        root.put("obj", inner);
        root.put("emptyObj", new LinkedHashMap<>());
        root.put("emptyArr", new java.util.ArrayList<>());
        root.put("arr", List.of(1, "x"));

        Object out = VariablePath.normalize(root);
        Map<?, ?> m = (Map<?, ?>) out;
        assertThat(m.get("n")).isEqualTo("2222");
        assertThat(m.get("b")).isEqualTo("true");
        assertThat(m.get("z")).isEqualTo("null");
        assertThat(((Map<?, ?>) m.get("obj")).get("amount")).isEqualTo("1.5");
        assertThat((Map<?, ?>) m.get("emptyObj")).isEmpty();
        assertThat((List<?>) m.get("emptyArr")).isEmpty();
        assertThat((List<?>) m.get("arr")).asList().containsExactly("1", "x");
        // 不修改入参
        assertThat(root.get("n")).isEqualTo(2222);
    }

    @Test
    @DisplayName("归一化后扁平表：null 变成文本 null，空容器不产生条目")
    void normalizeThenFlatten() {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("z", null);
        root.put("empty", new LinkedHashMap<>());
        Map<String, String> flat = VariablePath.flatten(VariablePath.normalize(root));
        assertThat(flat).containsEntry("z", "null");
        assertThat(flat).doesNotContainKey("empty");
    }
}