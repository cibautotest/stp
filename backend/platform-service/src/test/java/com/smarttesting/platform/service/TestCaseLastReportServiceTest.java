package com.smarttesting.platform.service;

import com.smarttesting.platform.entity.Report;
import com.smarttesting.platform.entity.TestCase;
import com.smarttesting.platform.mapper.ReportMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.when;

/** 用例最近报告状态补充单测（last_report_id → lastReportStatus） */
@ExtendWith(MockitoExtension.class)
class TestCaseLastReportServiceTest {

    @Mock private ReportMapper reportMapper;

    @InjectMocks
    private TestCaseService testCaseService;

    @Test
    @DisplayName("按 last_report_id 批量补充 lastReportStatus；无最近报告的用例保持 null")
    void fillLastReportStatus() {
        TestCase running = new TestCase();
        running.setId("c1");
        running.setLastReportId(11L);
        TestCase finished = new TestCase();
        finished.setId("c2");
        finished.setLastReportId(12L);
        TestCase none = new TestCase();
        none.setId("c3");

        Report r1 = new Report();
        r1.setId(11L);
        r1.setStatus("running");
        Report r2 = new Report();
        r2.setId(12L);
        r2.setStatus("success");
        when(reportMapper.selectBatchIds(anyCollection())).thenReturn(List.of(r1, r2));

        testCaseService.fillLastReportStatus(List.of(running, finished, none));

        assertThat(running.getLastReportStatus()).isEqualTo("running");
        assertThat(finished.getLastReportStatus()).isEqualTo("success");
        assertThat(none.getLastReportStatus()).isNull();
    }
}
