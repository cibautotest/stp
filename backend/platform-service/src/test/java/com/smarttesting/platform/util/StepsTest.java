package com.smarttesting.platform.util;

import com.smarttesting.platform.model.StepPayload;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 统一步骤列表工具单测：派生 NLP、opType 映射、缓存默认、载荷映射、变量扫描。
 */
class StepsTest {

    private static final String STEPS = "["
            + "{\"id\":\"s1\",\"type\":\"gotoUrl\",\"name\":\"打开首页\",\"params\":{\"url\":\"${env.bankUrl}\"}},"
            + "{\"id\":\"s2\",\"type\":\"act\",\"name\":\"选择账户\",\"params\":{\"text\":\"选择付款账户\"}},"
            + "{\"id\":\"s3\",\"type\":\"select\",\"name\":\"选下拉\",\"params\":{\"locate\":\"账户下拉\",\"option\":\"6222\"}},"
            + "{\"id\":\"s4\",\"type\":\"query\",\"name\":\"提取流水号\",\"params\":{\"demand\":\"提取流水号\",\"output\":\"runtime.txnId\"},\"cacheable\":false}"
            + "]";

    @Test
    @DisplayName("派生 NLP：每步一行，按类型模板渲染")
    void deriveNlp() {
        String nlp = Steps.deriveNlp(STEPS);
        assertThat(nlp).isEqualTo(
                "打开 ${env.bankUrl}\n选择付款账户\n在账户下拉下拉中选择「6222」\n提取：提取流水号 → ${runtime.txnId}");
    }

    @Test
    @DisplayName("空/非法 steps：deriveNlp 返回 null，hasSteps false（存量兼容）")
    void emptySteps() {
        assertThat(Steps.deriveNlp(null)).isNull();
        assertThat(Steps.deriveNlp("")).isNull();
        assertThat(Steps.deriveNlp("not-json")).isNull();
        assertThat(Steps.hasSteps(null)).isFalse();
        assertThat(Steps.hasSteps(STEPS)).isTrue();
    }

    @Test
    @DisplayName("opType 映射：结构化意图 select/datePicker/check → aiAct；提取 → aiQuery；导航原生")
    void opTypeMapping() {
        assertThat(Steps.opTypeOf("act")).isEqualTo("aiAct");
        assertThat(Steps.opTypeOf("select")).isEqualTo("aiAct");
        assertThat(Steps.opTypeOf("datePicker")).isEqualTo("aiAct");
        assertThat(Steps.opTypeOf("check")).isEqualTo("aiAct");
        assertThat(Steps.opTypeOf("tap")).isEqualTo("aiTap");
        assertThat(Steps.opTypeOf("query")).isEqualTo("aiQuery");
        assertThat(Steps.opTypeOf("ask")).isEqualTo("aiAsk");
        assertThat(Steps.opTypeOf("locate")).isEqualTo("aiLocate");
        assertThat(Steps.opTypeOf("reload")).isEqualTo("reload");
        assertThat(Steps.opTypeOf("javascript")).isEqualTo("javascript");
        assertThat(Steps.opTypeOf("unknown")).isEqualTo("aiAct");
    }

    @Test
    @DisplayName("缓存默认：提取类与 datePicker 默认 false，其余 true")
    void cacheDefaults() {
        assertThat(Steps.defaultCacheable("query")).isFalse();
        assertThat(Steps.defaultCacheable("ask")).isFalse();
        assertThat(Steps.defaultCacheable("locate")).isFalse();
        assertThat(Steps.defaultCacheable("datePicker")).isFalse();
        assertThat(Steps.defaultCacheable("act")).isTrue();
        assertThat(Steps.defaultCacheable("tap")).isTrue();
        assertThat(Steps.defaultCacheable("select")).isTrue();
    }

    @Test
    @DisplayName("载荷映射：opType/intent/cacheable/output 正确，显式 cacheable 优先")
    void toPayloads() {
        List<StepPayload> payloads = Steps.toPayloads(STEPS);
        assertThat(payloads).hasSize(4);
        StepPayload select = payloads.get(2);
        assertThat(select.getOpType()).isEqualTo("aiAct");
        assertThat(select.getIntent()).isEqualTo("在账户下拉下拉中选择「6222」");
        assertThat(select.getCacheable()).isTrue();
        StepPayload query = payloads.get(3);
        assertThat(query.getOpType()).isEqualTo("aiQuery");
        assertThat(query.getCacheable()).isFalse();
        assertThat(query.getOutput()).isEqualTo("runtime.txnId");
    }

    @Test
    @DisplayName("变量扫描：递归 params 收集 ${路径}（output 是变量名非引用，不计入）")
    void variableNames() {
        assertThat(Steps.variableNames(STEPS)).containsExactly("env.bankUrl");
        String nested = "[{\"id\":\"s1\",\"type\":\"input\",\"params\":{\"locate\":\"账号框\",\"value\":\"${case.payee}\",\"extra\":{\"note\":\"${env.memo}\"}}}]";
        assertThat(Steps.variableNames(nested)).containsExactly("case.payee", "env.memo");
    }

    @Test
    @DisplayName("存量 NLP 机械迁移：每非空行→act 步，动态行不缓存，toJson 往返")
    @SuppressWarnings("unchecked")
    void migrateFromNlp() {
        String nlp = "打开首页\n【动态】输入验证码\n\n点击提交";
        List<java.util.Map<String, Object>> steps = Steps.migrateFromNlp(nlp);
        assertThat(steps).hasSize(3);
        assertThat(steps.get(0).get("type")).isEqualTo("act");
        assertThat(steps.get(0).get("cacheable")).isEqualTo(true);
        assertThat(steps.get(1).get("cacheable")).isEqualTo(false);
        assertThat((java.util.Map<String, Object>) steps.get(1).get("params")).containsEntry("text", "输入验证码");
        String json = Steps.toJson(steps);
        assertThat(Steps.hasSteps(json)).isTrue();
        assertThat(Steps.deriveNlp(json)).isEqualTo("打开首页\n输入验证码\n点击提交");
        assertThat(Steps.migrateFromNlp(null)).isEmpty();
    }
}