package com.smarttesting.platform.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * CronUtils 单测
 * 覆盖点：5 段 cron 与 Quartz 6 段的转换、合法性校验、未来触发时间计算、可读描述。
 */
class CronUtilsTest {

    @Test
    @DisplayName("5 段 cron 转 Quartz 表达式（补秒位 + 未使用侧置 ?）")
    void toQuartzExpression() {
        assertThat(CronUtils.toQuartzExpression("0 2 * * *")).isEqualTo("0 0 2 * * ?");
        assertThat(CronUtils.toQuartzExpression("  0   2  * * * ")).isEqualTo("0 0 2 * * ?");
        assertThat(CronUtils.toQuartzExpression("30 9 * * 2")).isEqualTo("0 30 9 ? * 2");
        assertThat(CronUtils.toQuartzExpression("0 8 1 * *")).isEqualTo("0 0 8 1 * ?");
        assertThat(CronUtils.toQuartzExpression("0 0 2 * * ?")).isEqualTo("0 0 2 * * ?");
        assertThat(CronUtils.toQuartzExpression(null)).isNull();
    }

    @Test
    @DisplayName("非法表达式（小时越界 / 乱码 / 空）不通过校验")
    void invalidExpressions() {
        assertThat(CronUtils.isValid("0 2 * * *")).isTrue();
        assertThat(CronUtils.isValid("30 9 * * 2")).isTrue();
        assertThat(CronUtils.isValid("0 25 * * *")).isFalse();
        assertThat(CronUtils.isValid("not-a-cron")).isFalse();
        assertThat(CronUtils.isValid("")).isFalse();
        assertThat(CronUtils.isValid(null)).isFalse();
    }

    @Test
    @DisplayName("每天 02:00 的未来 5 次触发时间为连续 5 天")
    void nextTimesOfDailyCron() {
        List<LocalDateTime> times = CronUtils.nextTimes("0 2 * * *", 5);

        assertThat(times).hasSize(5);
        assertThat(times).allSatisfy(t -> {
            assertThat(t.getHour()).isEqualTo(2);
            assertThat(t.getMinute()).isZero();
        });
        for (int i = 1; i < times.size(); i++) {
            assertThat(times.get(i)).isAfter(times.get(i - 1));
            assertThat(times.get(i).toLocalDate()).isEqualTo(times.get(i - 1).toLocalDate().plusDays(1));
        }
    }

    @Test
    @DisplayName("非法表达式返回空列表而非抛异常")
    void nextTimesOfInvalidCron() {
        assertThat(CronUtils.nextTimes("0 25 * * *", 5)).isEmpty();
        assertThat(CronUtils.nextTimes("0 2 * * *", 0)).isEmpty();
    }

    @Test
    @DisplayName("可读描述覆盖每天 / 每周 / 每月")
    void describe() {
        assertThat(CronUtils.describe("0 2 * * *")).isEqualTo("每天 02:00");
        assertThat(CronUtils.describe("30 9 * * 2")).isEqualTo("每周一 09:30");
        assertThat(CronUtils.describe("0 8 1 * *")).isEqualTo("每月 1 日 08:00");
        assertThat(CronUtils.describe("0 25 * * *")).isEqualTo("无效表达式");
    }
}
