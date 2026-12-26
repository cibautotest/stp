package com.smarttesting.platform.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 用例步骤补充上下文（test_cases.step_contexts）纯逻辑：
 * JSON 稀疏对象 {"<0-based 非空行序号>": "<context>"} 的解析、校验、序列化与行匹配迁移。
 */
class StepContextsTest {

    @Test
    @DisplayName("normalize：trim 值、丢弃空值、键按数字排序并规范化")
    void normalizeTrimsAndCanonicalizes() {
        Map<Integer, String> out = StepContexts.normalize(
                "{ \"3\": \"  第三步上下文  \", \"1\": \"第一步上下文\", \"2\": \"   \" }", 4);
        assertThat(out.keySet()).containsExactly(1, 3);
        assertThat(out.get(1)).isEqualTo("第一步上下文");
        assertThat(out.get(3)).isEqualTo("第三步上下文");
    }

    @Test
    @DisplayName("normalize：空串 / {} / null 视为空映射")
    void normalizeEmpty() {
        assertThat(StepContexts.normalize(null, 3)).isEmpty();
        assertThat(StepContexts.normalize("", 3)).isEmpty();
        assertThat(StepContexts.normalize("{}", 3)).isEmpty();
    }

    @Test
    @DisplayName("normalize：非法 JSON / 非对象 / 非字符串值 / 非法键 / 越界键 抛 IllegalArgumentException")
    void normalizeRejectsInvalid() {
        assertThatThrownBy(() -> StepContexts.normalize("not json", 2)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> StepContexts.normalize("[]", 2)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> StepContexts.normalize("{\"0\": 123}", 2)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> StepContexts.normalize("{\"a\": \"x\"}", 2)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> StepContexts.normalize("{\"-1\": \"x\"}", 2)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> StepContexts.normalize("{\"2\": \"x\"}", 2)).isInstanceOf(IllegalArgumentException.class);
        // 尾部空白行不计入非空行数：1 个非空行时 key=1 越界
        assertThatThrownBy(() -> StepContexts.normalize("{\"1\": \"x\"}", 1)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("normalize：单步超过 2000 字符或整体 JSON 超过 20000 字符被拒绝")
    void normalizeLengthLimits() {
        String tooLong = "a".repeat(StepContexts.MAX_CONTEXT_LENGTH + 1);
        assertThatThrownBy(() -> StepContexts.normalize("{\"0\":\"" + tooLong + "\"}", 1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("2000");
        String big = "b".repeat(StepContexts.MAX_CONTEXT_LENGTH);
        Map<Integer, String> map = new LinkedHashMap<>();
        for (int i = 0; i < 11; i++) map.put(i, big);
        assertThatThrownBy(() -> StepContexts.toJsonChecked(map)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("toJson：键按数字升序、正确转义引号与换行，空映射输出 {}")
    void toJsonCanonical() {
        Map<Integer, String> map = new LinkedHashMap<>();
        map.put(10, "后");
        map.put(2, "含\"引号\"\n换行");
        assertThat(StepContexts.toJson(map)).isEqualTo("{\"2\":\"含\\\"引号\\\"\\n换行\",\"10\":\"后\"}");
        assertThat(StepContexts.toJson(Collections.emptyMap())).isEqualTo("{}");
    }

    @Test
    @DisplayName("countNonEmptyLines：忽略空白行，兼容 CRLF")
    void countNonEmptyLines() {
        assertThat(StepContexts.countNonEmptyLines("步骤1\r\n\r\n  步骤2\n  \n步骤3")).isEqualTo(3);
        assertThat(StepContexts.countNonEmptyLines("  ")).isEqualTo(0);
        assertThat(StepContexts.countNonEmptyLines(null)).isEqualTo(0);
    }

    @Test
    @DisplayName("migrate：文本完全相同的行保留 context；等长替换沿用原行；新增行无 context；删除行丢弃")
    void migrateByLineMatching() {
        String oldNlp = "点击打开下拉框\n选择目标选项\n点击查询";
        String oldJson = "{\"0\":\"很长的下拉框，向下滚动再匹配\"}";

        // 修改第 2 行文本（等长替换）：第 1 行上下文保留
        assertThat(StepContexts.migrate(oldJson, oldNlp, "点击打开下拉框\n选择第二个选项\n点击查询"))
                .isEqualTo(Map.of(0, "很长的下拉框，向下滚动再匹配"));

        // 在第 1 行前插入新行：后续整体后移，上下文跟着原行移动
        assertThat(StepContexts.migrate(oldJson, oldNlp, "打开页面\n点击打开下拉框\n选择目标选项\n点击查询"))
                .isEqualTo(Map.of(1, "很长的下拉框，向下滚动再匹配"));

        // 第 1 行被删除：该行 context 丢弃
        assertThat(StepContexts.migrate(oldJson, oldNlp, "选择目标选项\n点击查询")).isEmpty();

        // 第 1 行被拆成两行（行数不等且非等长替换）：按策略丢弃，不猜测归属
        assertThat(StepContexts.migrate(oldJson, oldNlp, "点击打开\n下拉框\n选择目标选项\n点击查询")).isEmpty();
    }

    @Test
    @DisplayName("migrate：多处修改按等长区间分别沿用原行")
    void migrateMixedGaps() {
        String oldNlp = "A\nB\nC\nD";
        String oldJson = "{\"0\":\"ctxA\",\"2\":\"ctxC\",\"3\":\"ctxD\"}";
        // B 替换为 B2（等长）；C+D 之间删除 D
        Map<Integer, String> migrated = StepContexts.migrate(oldJson, oldNlp, "A\nB2\nC");
        assertThat(migrated).containsEntry(0, "ctxA").containsEntry(2, "ctxC").doesNotContainKey(3);
    }

    @Test
    @DisplayName("valuesLenient：容忍脏数据，只返回有效非空 context 值供变量引用扫描")
    void valuesLenient() {
        assertThat(StepContexts.valuesLenient("{\"0\":\"看 ${env.x}\",\"bad\":\"忽略\",\"1\":123}"))
                .containsExactly("看 ${env.x}");
        assertThat(StepContexts.valuesLenient("not-json")).isEmpty();
        assertThat(StepContexts.valuesLenient(null)).isEmpty();
    }

    @Test
    @DisplayName("parseLenient：用于已落库/展示，容忍非法项（不抛异常）")
    void parseLenient() {
        Map<Integer, String> parsed = StepContexts.parseLenient("{\"0\":\"  a  \",\"x\":\"b\",\"1\":\"\"}");
        assertThat(parsed).containsExactly(Map.entry(0, "a"));
    }
}
