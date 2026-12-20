package com.smarttesting.platform.service;

import com.baomidou.mybatisplus.core.conditions.AbstractWrapper;
import com.smarttesting.platform.entity.NlpOptimizeRecord;
import com.smarttesting.platform.mapper.NlpOptimizeRecordMapper;
import com.smarttesting.platform.model.NlpOptimizeStats;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * AI 优化采纳率：原样保留的 AI 步骤才算采纳；统计口径与聚合。
 */
@ExtendWith(MockitoExtension.class)
class NlpOptimizeStatsServiceTest {

    @Mock
    private NlpOptimizeRecordMapper mapper;

    @InjectMocks
    private NlpOptimizeStatsService service;

    private static NlpOptimizeRecord record(String id, String status, int ai, Integer adopted, LocalDateTime at) {
        NlpOptimizeRecord r = new NlpOptimizeRecord();
        r.setId(id);
        r.setStatus(status);
        r.setAiStepCount(ai);
        r.setAdoptedStepCount(adopted);
        r.setOriginalNlp("点击登录按钮\n在账号框输入 admin\n在密码框输入 123456");
        r.setCreatedAt(at);
        return r;
    }

    @Test
    @DisplayName("采纳的步骤 = 应用后文本里原样保留的 AI 步骤；改过 / 删掉的不算，用户新增的不计入分母")
    void countsAdoptedSteps() {
        assertThat(NlpOptimizeStatsService.countAdopted(
                "点击登录按钮\n在账号框输入 admin\n在密码框输入 123456",
                "点击登录按钮\n在账号框输入 admin01\n勾选记住我\n在密码框输入 123456")).isEqualTo(2);
        // 同一行出现两次时按次数对应
        assertThat(NlpOptimizeStatsService.countAdopted("点击下一页\n点击下一页", "点击下一页")).isEqualTo(1);
        assertThat(NlpOptimizeStatsService.countAdopted("A\nB", "")).isZero();
        assertThat(NlpOptimizeStatsService.countAdopted("", "A")).isZero();
    }

    @Test
    @DisplayName("应用：条件更新（仅 status=shown 时生效），回填用例、最终文本，并由程序算出采纳的步骤数")
    void applyFillsAdoptedCount() {
        NlpOptimizeRecord r = record("o1", "shown", 3, null, LocalDateTime.now());
        NlpOptimizeRecord saved = record("o1", "applied", 3, 2, LocalDateTime.now());
        saved.setCaseId("c1");
        when(mapper.selectById("o1")).thenReturn(r, saved);
        when(mapper.update(isNull(), any())).thenReturn(1);

        NlpOptimizeRecord updated = service.reportAdoption("o1", "apply", "c1", "点击登录按钮\n改过的步骤\n在密码框输入 123456", null);

        assertThat(updated.getStatus()).isEqualTo("applied");
        assertThat(updated.getCaseId()).isEqualTo("c1");
        assertThat(updated.getAdoptedStepCount()).isEqualTo(2);
        // 更新语句本身：条件带 status=shown，写入的是记录状态 applied（不是动作名 apply）
        @SuppressWarnings("unchecked")
        ArgumentCaptor<AbstractWrapper<NlpOptimizeRecord, ?, ?>> wrapper = ArgumentCaptor.forClass(AbstractWrapper.class);
        verify(mapper).update(isNull(), wrapper.capture());
        assertThat(wrapper.getValue().getSqlSet()).contains("status=").contains("case_id=").contains("adopted_step_count=");
        // 条件部分的参数在拼接 SQL 片段时才登记，先取一次 where 片段
        assertThat(wrapper.getValue().getSqlSegment()).contains("id =").contains("status =");
        assertThat(wrapper.getValue().getParamNameValuePairs().values()).contains("applied", "shown", "o1", "c1", 2);
        verify(mapper, never()).updateById(any(NlpOptimizeRecord.class));
    }

    @Test
    @DisplayName("放弃：条件更新为 discarded")
    void discardMarksStatus() {
        NlpOptimizeRecord r = record("o2", "shown", 2, null, LocalDateTime.now());
        NlpOptimizeRecord saved = record("o2", "discarded", 2, null, LocalDateTime.now());
        when(mapper.selectById("o2")).thenReturn(r, saved);
        when(mapper.update(isNull(), any())).thenReturn(1);
        NlpOptimizeRecord updated = service.reportAdoption("o2", "discard", null, null, null);
        assertThat(updated.getStatus()).isEqualTo("discarded");
        assertThat(updated.getAdoptedStepCount()).isNull();
        @SuppressWarnings("unchecked")
        ArgumentCaptor<AbstractWrapper<NlpOptimizeRecord, ?, ?>> wrapper = ArgumentCaptor.forClass(AbstractWrapper.class);
        verify(mapper).update(isNull(), wrapper.capture());
        assertThat(wrapper.getValue().getSqlSegment()).contains("status =");
        assertThat(wrapper.getValue().getParamNameValuePairs().values()).contains("discarded", "shown", "o2");
    }

    @Test
    @DisplayName("重复上报：记录已处置，直接返回库里当前状态，不再更新")
    void reportIsIdempotent() {
        NlpOptimizeRecord applied = record("o3", "applied", 2, 2, LocalDateTime.now());
        when(mapper.selectById("o3")).thenReturn(applied);
        NlpOptimizeRecord updated = service.reportAdoption("o3", "discard", null, null, null);
        assertThat(updated.getStatus()).isEqualTo("applied");
        assertThat(updated.getAdoptedStepCount()).isEqualTo(2);
        verify(mapper, never()).update(any(), any());
    }

    @Test
    @DisplayName("并发上报：读到 shown 但条件更新影响 0 行（已被另一次上报处置）→ 返回库里当前状态，不覆盖")
    void lostRaceReturnsCurrentState() {
        NlpOptimizeRecord shown = record("o4", "shown", 2, null, LocalDateTime.now());
        NlpOptimizeRecord applied = record("o4", "applied", 2, 2, LocalDateTime.now());
        when(mapper.selectById("o4")).thenReturn(shown, applied);
        when(mapper.update(isNull(), any())).thenReturn(0);
        NlpOptimizeRecord updated = service.reportAdoption("o4", "discard", null, null, null);
        assertThat(updated.getStatus()).isEqualTo("applied");
        assertThat(updated.getAdoptedStepCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("不能替别人上报：记录归属人与当前用户不一致 → IllegalArgumentException")
    void rejectsOtherUsersRecord() {
        NlpOptimizeRecord others = record("o9", "shown", 1, null, LocalDateTime.now());
        others.setUserId("8");
        when(mapper.selectById("o9")).thenReturn(others);
        assertThatThrownBy(() -> service.reportAdoption("o9", "apply", null, "A", "7"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("无权");
    }

    @Test
    @DisplayName("记录不存在或动作非法 → IllegalArgumentException")
    void rejectsBadInput() {
        when(mapper.selectById("gone")).thenReturn(null);
        assertThatThrownBy(() -> service.reportAdoption("gone", "apply", null, "A", null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.reportAdoption("x", "delete", null, null, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("统计：步骤采纳率只看已应用的记录；应用率 = 应用次数 / 优化次数；按天给出近 7 日")
    void aggregatesStats() {
        // 固定为“今天”的固定时刻，避免凌晨 00:00~02:00 运行时 now.minusHours(1/2) 跨到前一天
        LocalDateTime today = LocalDate.now().atStartOfDay();
        List<NlpOptimizeRecord> rows = new ArrayList<>();
        rows.add(record("a", "applied", 4, 3, today.plusHours(1)));
        rows.add(record("b", "applied", 2, 2, today.plusHours(2)));
        rows.add(record("c", "discarded", 5, 0, today.minusDays(3).plusHours(10)));
        rows.add(record("d", "shown", 1, null, today.minusDays(1).plusHours(10)));
        when(mapper.selectList(ArgumentMatchers.<com.baomidou.mybatisplus.core.conditions.Wrapper<NlpOptimizeRecord>>any())).thenReturn(rows);

        NlpOptimizeStats s = service.stats(30);

        assertThat(s.getOptimizeCount()).isEqualTo(4);
        assertThat(s.getAppliedCount()).isEqualTo(2);
        assertThat(s.getDiscardedCount()).isEqualTo(1);
        assertThat(s.getApplyRate()).isEqualTo(50.0);
        assertThat(s.getAiStepCount()).isEqualTo(6);
        assertThat(s.getAdoptedStepCount()).isEqualTo(5);
        assertThat(s.getStepAdoptionRate()).isEqualTo(83.3);
        assertThat(s.getDaily()).hasSize(7);
        NlpOptimizeStats.Day first = s.getDaily().get(6);
        assertThat(first.getOptimizeCount()).isEqualTo(2);
        assertThat(first.getAppliedCount()).isEqualTo(2);
        assertThat(first.getStepAdoptionRate()).isEqualTo(83.3);
    }

    @Test
    @DisplayName("没有任何数据时比率返回 null，不出现除零")
    void emptyStats() {
        when(mapper.selectList(ArgumentMatchers.<com.baomidou.mybatisplus.core.conditions.Wrapper<NlpOptimizeRecord>>any())).thenReturn(new ArrayList<>());
        NlpOptimizeStats s = service.stats(30);
        assertThat(s.getOptimizeCount()).isZero();
        assertThat(s.getApplyRate()).isNull();
        assertThat(s.getStepAdoptionRate()).isNull();
        assertThat(s.getDaily()).hasSize(7);
    }

    @Test
    @DisplayName("窗口天数会被限制在 1~365；逐日天数不超过窗口天数")
    void windowIsClamped() {
        when(mapper.selectList(ArgumentMatchers.<com.baomidou.mybatisplus.core.conditions.Wrapper<NlpOptimizeRecord>>any())).thenReturn(new ArrayList<>());
        assertThat(service.stats(0).getWindowDays()).isEqualTo(1);
        assertThat(service.stats(1000).getWindowDays()).isEqualTo(365);
        assertThat(service.stats(3).getDaily()).hasSize(3);
    }

    @Test
    @DisplayName("登记：只把 AI 实际产出的步骤计入分母，透传 / 回退的原文步骤不算")
    void recordsOnlyAiProducedSteps() {
        com.smarttesting.platform.model.NlpOptimizeResult result = new com.smarttesting.platform.model.NlpOptimizeResult();
        result.setMode("rewrite");
        result.setNlp("点击登录按钮\n批量填写：输入[姓名]=张三\n在密码框输入 123456");
        com.smarttesting.platform.model.NlpOptimizeResult.Step ai = new com.smarttesting.platform.model.NlpOptimizeResult.Step();
        ai.setInstruction("点击登录按钮");
        ai.setAiProduced(true);
        com.smarttesting.platform.model.NlpOptimizeResult.Step passthrough = new com.smarttesting.platform.model.NlpOptimizeResult.Step();
        passthrough.setInstruction("批量填写：输入[姓名]=张三");
        com.smarttesting.platform.model.NlpOptimizeResult.Step fallback = new com.smarttesting.platform.model.NlpOptimizeResult.Step();
        fallback.setInstruction("在密码框输入 123456");
        result.setSteps(new ArrayList<>(List.of(ai, passthrough, fallback)));
        List<NlpOptimizeRecord> inserted = new ArrayList<>();
        org.mockito.Mockito.doAnswer(inv -> { inserted.add(inv.getArgument(0)); return 1; }).when(mapper).insert(any(NlpOptimizeRecord.class));

        String id = service.recordShown(result, "create", "7", "p1", 1200);

        assertThat(inserted).hasSize(1);
        assertThat(inserted.get(0).getAiStepCount()).isEqualTo(1);
        assertThat(inserted.get(0).getOriginalNlp()).isEqualTo("点击登录按钮");
        assertThat(inserted.get(0).getSource()).isEqualTo("create");
        assertThat(inserted.get(0).getDurationMs()).isEqualTo(1200);
        assertThat(id).isNull();
    }
}
