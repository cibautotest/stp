package com.smarttesting.platform.util;

import org.quartz.CronExpression;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.TimeZone;

/**
 * cron 表达式工具：面向用户的是 5 段（分 时 日 月 周），Quartz 需要 6 段（含秒）。
 * 周字段沿用 Quartz 约定：1=周日 … 7=周六。
 */
public final class CronUtils {

    private static final String[] QUARTZ_WEEK_NAMES = {"日", "一", "二", "三", "四", "五", "六"};

    private CronUtils() {
    }

    /**
     * 5 段 cron 转 Quartz 表达式：补秒位，并把未使用的一侧（日/周）置为 {@code ?}。
     *
     * Quartz 不接受同时指定 day-of-month 与 day-of-week，5 段表达式里「周」为 * 时表示按日/按月，
     * 此时周字段置 ?；否则按周执行，日字段置 ?。
     */
    public static String toQuartzExpression(String fiveFieldCron) {
        if (fiveFieldCron == null) {
            return null;
        }
        String cron = fiveFieldCron.trim().replaceAll("\\s+", " ");
        if (cron.isEmpty()) {
            return cron;
        }
        String[] fields = cron.split(" ");
        if (fields.length != 5) {
            return cron;
        }
        String dayOfMonth = fields[2];
        String dayOfWeek = fields[4];
        if (isWildcard(dayOfWeek)) {
            return "0 " + fields[0] + " " + fields[1] + " " + dayOfMonth + " " + fields[3] + " ?";
        }
        return "0 " + fields[0] + " " + fields[1] + " ? " + fields[3] + " " + dayOfWeek;
    }

    /**
     * 校验表达式合法且能算出下一次触发时间。
     */
    public static boolean isValid(String fiveFieldCron) {
        if (fiveFieldCron == null || fiveFieldCron.isBlank()) {
            return false;
        }
        try {
            CronExpression expression = new CronExpression(toQuartzExpression(fiveFieldCron));
            expression.setTimeZone(TimeZone.getDefault());
            return expression.getNextValidTimeAfter(new Date()) != null;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * 未来 N 次触发时间（计算不出则提前结束）。
     */
    public static List<LocalDateTime> nextTimes(String fiveFieldCron, int count) {
        List<LocalDateTime> times = new ArrayList<>();
        if (count <= 0) {
            return times;
        }
        try {
            CronExpression expression = new CronExpression(toQuartzExpression(fiveFieldCron));
            expression.setTimeZone(TimeZone.getDefault());
            Date cursor = new Date();
            for (int i = 0; i < count; i++) {
                Date next = expression.getNextValidTimeAfter(cursor);
                if (next == null) {
                    break;
                }
                times.add(LocalDateTime.ofInstant(next.toInstant(), ZoneId.systemDefault()));
                cursor = next;
            }
        } catch (Exception e) {
            return times;
        }
        return times;
    }

    /**
     * 人类可读描述（仅覆盖查看场景的常见形态，其余归为「自定义周期」）。
     */
    public static String describe(String fiveFieldCron) {
        if (!isValid(fiveFieldCron)) {
            return "无效表达式";
        }
        String[] fields = fiveFieldCron.trim().replaceAll("\\s+", " ").split(" ");
        if (fields.length != 5) {
            return "自定义周期";
        }
        String minute = fields[0];
        String hour = fields[1];
        String dayOfMonth = fields[2];
        String dayOfWeek = fields[4];
        if (!isNumeric(minute) || !isNumeric(hour)) {
            return "自定义周期";
        }
        String time = String.format("%02d:%02d", Integer.parseInt(hour), Integer.parseInt(minute));
        boolean everyDay = isWildcard(dayOfMonth);
        boolean everyWeekDay = isWildcard(dayOfWeek);
        if (everyDay && everyWeekDay) {
            return "每天 " + time;
        }
        if (everyDay) {
            StringBuilder sb = new StringBuilder("每周");
            String[] days = dayOfWeek.split(",");
            for (int i = 0; i < days.length; i++) {
                sb.append(weekName(days[i]));
                if (i < days.length - 1) {
                    sb.append("、");
                }
            }
            return sb.append(" ").append(time).toString();
        }
        if (everyWeekDay) {
            return "每月 " + dayOfMonth + " 日 " + time;
        }
        return "自定义周期";
    }

    private static String weekName(String field) {
        if (!isNumeric(field)) {
            return field;
        }
        int value = Integer.parseInt(field);
        return value >= 1 && value <= 7 ? QUARTZ_WEEK_NAMES[value - 1] : field;
    }

    private static boolean isWildcard(String field) {
        return "*".equals(field) || "?".equals(field);
    }

    private static boolean isNumeric(String field) {
        if (field == null || field.isEmpty()) {
            return false;
        }
        for (int i = 0; i < field.length(); i++) {
            if (!Character.isDigit(field.charAt(i))) {
                return false;
            }
        }
        return true;
    }
}
