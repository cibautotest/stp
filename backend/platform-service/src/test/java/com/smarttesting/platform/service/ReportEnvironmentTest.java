package com.smarttesting.platform.service;

import com.smarttesting.platform.entity.Environment;
import com.smarttesting.platform.entity.ExecutionRecord;
import com.smarttesting.platform.entity.Report;
import com.smarttesting.platform.mapper.EnvironmentMapper;
import com.smarttesting.platform.mapper.ExecutionRecordMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 报告补充环境名：按 execution_id → execution_record.environment_id → environments.name；环境已删 → null */
@ExtendWith(MockitoExtension.class)
class ReportEnvironmentTest {

    @Mock private ExecutionRecordMapper executionRecordMapper;
    @Mock private EnvironmentMapper environmentMapper;

    @InjectMocks
    private ReportService reportService;

    private static Report report(String executionId) {
        Report r = new Report();
        r.setExecutionId(executionId);
        return r;
    }

    private static ExecutionRecord record(String executionId, String envId) {
        ExecutionRecord r = new ExecutionRecord();
        r.setExecutionId(executionId);
        r.setEnvironmentId(envId);
        return r;
    }

    @Test
    @DisplayName("有环境 → 补充名称；环境已删除 → 名称 null 但保留 id；无环境 → 两者皆空")
    void attach() {
        Report inEnv = report("ex1");
        Report deletedEnv = report("ex2");
        Report noEnv = report("ex3");
        Report legacy = report(null);
        when(executionRecordMapper.selectList(any())).thenReturn(List.of(
                record("ex1", "e1"), record("ex2", "e9"), record("ex3", null)));
        Environment uat = new Environment();
        uat.setId("e1");
        uat.setName("UAT");
        when(environmentMapper.selectList(any())).thenReturn(List.of(uat));

        reportService.attachEnvironmentNames(List.of(inEnv, deletedEnv, noEnv, legacy));

        assertThat(inEnv.getEnvironmentId()).isEqualTo("e1");
        assertThat(inEnv.getEnvironmentName()).isEqualTo("UAT");
        assertThat(deletedEnv.getEnvironmentId()).isEqualTo("e9");
        assertThat(deletedEnv.getEnvironmentName()).isNull();
        assertThat(noEnv.getEnvironmentId()).isNull();
        assertThat(legacy.getEnvironmentName()).isNull();
    }

    @Test
    @DisplayName("报告都没有 executionId → 不查库")
    void skipQuery() {
        reportService.attachEnvironmentNames(List.of(report(null)));
        verify(executionRecordMapper, never()).selectList(any());
        reportService.attachEnvironmentNames(List.of());
    }
}
