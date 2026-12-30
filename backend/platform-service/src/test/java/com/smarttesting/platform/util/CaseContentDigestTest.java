package com.smarttesting.platform.util;

import com.smarttesting.platform.entity.TestCase;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 用例内容哈希单测：steps 变更必须改变哈希（录制脚本 STALE 竞态保护依赖）。
 */
class CaseContentDigestTest {

    private static TestCase caseWith(String nlp, String yaml, String steps) {
        TestCase tc = new TestCase();
        tc.setNlp(nlp);
        tc.setYamlFlow(yaml);
        tc.setSteps(steps);
        return tc;
    }

    @Test
    @DisplayName("steps 变更 → 哈希变化")
    void stepsChangeDigest() {
        String a = CaseContentDigest.digest(caseWith("打开首页", null, "[{\"id\":\"s1\",\"type\":\"act\"}]"));
        String b = CaseContentDigest.digest(caseWith("打开首页", null, "[{\"id\":\"s1\",\"type\":\"tap\"}]"));
        assertThat(a).isNotEqualTo(b);
    }

    @Test
    @DisplayName("nlp/yaml/steps 全同 → 哈希稳定；null 与空串等价")
    void stableDigest() {
        String a = CaseContentDigest.digest(caseWith("打开首页", "tasks: []", "[{\"id\":\"s1\"}]"));
        String b = CaseContentDigest.digest(caseWith("打开首页", "tasks: []", "[{\"id\":\"s1\"}]"));
        assertThat(a).isEqualTo(b);
        assertThat(CaseContentDigest.digest(caseWith("x", null, null)))
                .isEqualTo(CaseContentDigest.digest(caseWith("x", "", "")));
    }
}