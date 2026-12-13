package com.smarttesting.platform.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.smarttesting.platform.entity.NlpOptimizeRecord;
import com.smarttesting.platform.mapper.NlpOptimizeRecordMapper;
import com.smarttesting.platform.model.NlpOptimizeResult;
import com.smarttesting.platform.model.NlpOptimizeStats;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * AI 优化采纳率：每次优化成功返回时记一条，前端在用户"应用 / 放弃"后上报，
 * 采纳的步骤数由这里拿最终文本与优化结果比对得出。
 */
@Slf4j
@Service
public class NlpOptimizeStatsService {

    private static final DateTimeFormatter DAY_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    @Resource
    private NlpOptimizeRecordMapper nlpOptimizeRecordMapper;

    /**
     * 优化成功后登记一条记录，返回记录 id；统计出错不影响优化本身。
     * 分母只算 AI 实际产出的步骤：透传的原文行（动态 / 文件 / 批量填写）和回退的原步骤不算。
     */
    public String recordShown(NlpOptimizeResult result, String source, String userId, String projectId, long durationMs) {
        try {
            StringBuilder aiNlp = new StringBuilder();
            int aiStepCount = 0;
            if (result.getSteps() != null) {
                for (NlpOptimizeResult.Step step : result.getSteps()) {
                    if (step == null || !step.isAiProduced()) continue;
                    if (aiStepCount > 0) aiNlp.append('\n');
                    aiNlp.append(step.getInstruction() == null ? "" : step.getInstruction());
                    aiStepCount++;
                }
            }
            NlpOptimizeRecord record = new NlpOptimizeRecord();
            record.setUserId(userId);
            record.setProjectId(projectId);
            record.setSource(source == null || source.isBlank() ? "detail" : source.trim());
            record.setMode(result.getMode());
            record.setStatus(NlpOptimizeRecord.STATUS_SHOWN);
            record.setAiStepCount(aiStepCount);
            record.setOriginalNlp(aiNlp.toString());
            record.setDurationMs((int) Math.min(Integer.MAX_VALUE, durationMs));
            nlpOptimizeRecordMapper.insert(record);
            return record.getId();
        } catch (RuntimeException e) {
            log.warn("[NlpOptimize] 保存优化记录失败（不影响优化结果）: {}", e.getMessage());
            return null;
        }
    }

    /**
     * 应用 / 放弃。只允许发起优化的用户本人上报；用条件更新（status=shown 才生效）保证
     * 重复 / 并发上报只有第一次生效，之后返回库里当前状态（幂等）。
     */
    public NlpOptimizeRecord reportAdoption(String id, String action, String caseId, String finalNlp, String currentUserId) {
        if (!"apply".equals(action) && !"discard".equals(action)) {
            throw new IllegalArgumentException("action 必须是 apply / discard");
        }
        NlpOptimizeRecord record = id == null ? null : nlpOptimizeRecordMapper.selectById(id);
        if (record == null) {
            throw new IllegalArgumentException("优化记录不存在: " + id);
        }
        if (record.getUserId() != null && !record.getUserId().equals(currentUserId)) {
            throw new IllegalArgumentException("无权上报他人的优化记录");
        }
        if (!NlpOptimizeRecord.STATUS_SHOWN.equals(record.getStatus())) return record;
        String nextStatus = "apply".equals(action) ? NlpOptimizeRecord.STATUS_APPLIED : NlpOptimizeRecord.STATUS_DISCARDED;
        UpdateWrapper<NlpOptimizeRecord> update = new UpdateWrapper<NlpOptimizeRecord>()
                .eq("id", id)
                .eq("status", NlpOptimizeRecord.STATUS_SHOWN)
                .set("status", nextStatus);
        if ("apply".equals(action)) {
            update.set("case_id", caseId)
                    .set("final_nlp", finalNlp)
                    .set("adopted_step_count", countAdopted(record.getOriginalNlp(), finalNlp));
        }
        nlpOptimizeRecordMapper.update(null, update);
        NlpOptimizeRecord current = nlpOptimizeRecordMapper.selectById(id);
        return current != null ? current : record;
    }

    /** 近 N 天的汇总 + 近 7 日逐日（窗口不足 7 天时逐日天数等于窗口天数） */
    public NlpOptimizeStats stats(int days) {
        int window = Math.min(Math.max(days, 1), 365);
        int dailyDays = Math.min(7, window);
        LocalDateTime since = LocalDate.now().atStartOfDay().minusDays(window - 1L);
        List<NlpOptimizeRecord> rows = nlpOptimizeRecordMapper.selectList(new LambdaQueryWrapper<NlpOptimizeRecord>()
                .ge(NlpOptimizeRecord::getCreatedAt, since));

        NlpOptimizeStats s = new NlpOptimizeStats();
        s.setWindowDays(window);
        Map<String, NlpOptimizeStats.Day> byDay = new HashMap<>();
        Map<String, int[]> daySteps = new HashMap<>();
        List<NlpOptimizeStats.Day> daily = new ArrayList<>();
        LocalDate today = LocalDate.now();
        for (int i = dailyDays - 1; i >= 0; i--) {
            NlpOptimizeStats.Day day = new NlpOptimizeStats.Day();
            day.setDate(today.minusDays(i).format(DAY_FORMAT));
            daily.add(day);
            byDay.put(day.getDate(), day);
        }
        for (NlpOptimizeRecord row : rows) {
            s.setOptimizeCount(s.getOptimizeCount() + 1);
            String dayKey = row.getCreatedAt() == null ? null : row.getCreatedAt().toLocalDate().format(DAY_FORMAT);
            NlpOptimizeStats.Day day = dayKey == null ? null : byDay.get(dayKey);
            if (day != null) day.setOptimizeCount(day.getOptimizeCount() + 1);
            if (NlpOptimizeRecord.STATUS_APPLIED.equals(row.getStatus())) {
                int ai = row.getAiStepCount() == null ? 0 : row.getAiStepCount();
                int adopted = row.getAdoptedStepCount() == null ? 0 : row.getAdoptedStepCount();
                s.setAppliedCount(s.getAppliedCount() + 1);
                s.setAiStepCount(s.getAiStepCount() + ai);
                s.setAdoptedStepCount(s.getAdoptedStepCount() + adopted);
                if (day != null) {
                    day.setAppliedCount(day.getAppliedCount() + 1);
                    int[] steps = daySteps.computeIfAbsent(dayKey, k -> new int[2]);
                    steps[0] += ai;
                    steps[1] += adopted;
                }
            } else if (NlpOptimizeRecord.STATUS_DISCARDED.equals(row.getStatus())) {
                s.setDiscardedCount(s.getDiscardedCount() + 1);
            }
        }
        s.setApplyRate(percent(s.getAppliedCount(), s.getOptimizeCount()));
        s.setStepAdoptionRate(percent(s.getAdoptedStepCount(), s.getAiStepCount()));
        for (NlpOptimizeStats.Day day : daily) {
            int[] steps = daySteps.get(day.getDate());
            if (steps != null) day.setStepAdoptionRate(percent(steps[1], steps[0]));
        }
        s.setDaily(daily);
        return s;
    }

    /**
     * 应用后文本里原样保留的 AI 步骤数：逐行比对（忽略首尾空白与空行），同一行出现多次按次数对应。
     * 改过的、删掉的都不算采纳；用户新增的行不影响结果。
     */
    static int countAdopted(String originalNlp, String finalNlp) {
        Map<String, Integer> remaining = new HashMap<>();
        for (String line : splitLines(finalNlp)) remaining.merge(line, 1, Integer::sum);
        int adopted = 0;
        for (String line : splitLines(originalNlp)) {
            Integer count = remaining.get(line);
            if (count != null && count > 0) {
                adopted += 1;
                remaining.put(line, count - 1);
            }
        }
        return adopted;
    }

    private static List<String> splitLines(String text) {
        List<String> out = new ArrayList<>();
        if (text == null) return out;
        for (String line : text.split("\\r?\\n")) {
            String trimmed = line.trim();
            if (!trimmed.isEmpty()) out.add(trimmed);
        }
        return out;
    }

    private static Double percent(int part, int total) {
        if (total <= 0) return null;
        return Math.round(part * 1000.0 / total) / 10.0;
    }
}
