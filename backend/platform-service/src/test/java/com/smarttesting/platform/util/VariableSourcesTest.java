package com.smarttesting.platform.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class VariableSourcesTest {

    @Test
    @DisplayName("解析来源：只保留取值合法的路径，JSON 损坏或为空时返回空表")
    void parseKeepsOnlyValidValues() {
        Map<String, String> parsed = VariableSources.parse(
                "{\"a\":\"manual\",\"b\":\"import\",\"c\":\"plugin\",\"d\":\"unknown\",\"e\":\"\"}");
        assertThat(parsed).containsOnlyKeys("a", "b", "c");
        assertThat(VariableSources.parse(null)).isEmpty();
        assertThat(VariableSources.parse("not json")).isEmpty();
        assertThat(VariableSources.parse("[1,2]")).isEmpty();
    }

    @Test
    @DisplayName("对齐：丢掉变量里已不存在的路径，没有记录的路径按手工")
    void alignDropsMissingAndDefaultsManual() {
        Map<String, String> sources = new LinkedHashMap<>();
        sources.put("a", "import");
        sources.put("gone", "plugin");
        sources.put("baseUrl", "plugin");
        Map<String, String> flat = new LinkedHashMap<>();
        flat.put("baseUrl", "https://x");
        flat.put("a", "1");
        flat.put("new", "2");

        Map<String, String> aligned = VariableSources.align(sources, flat);

        assertThat(aligned).containsExactly(Map.entry("a", "import"), Map.entry("new", "manual"));
    }

    @Test
    @DisplayName("序列化：顺序稳定，空表序列化为空对象")
    void toJsonIsStable() {
        Map<String, String> sources = new LinkedHashMap<>();
        sources.put("b", "plugin");
        sources.put("a", "manual");
        assertThat(VariableSources.toJson(sources)).isEqualTo("{\"b\":\"plugin\",\"a\":\"manual\"}");
        assertThat(VariableSources.toJson(new LinkedHashMap<>())).isEqualTo("{}");
    }
}
