package com.smarttesting.platform.service;

import com.smarttesting.platform.entity.Environment;
import com.smarttesting.platform.entity.PlanReport;
import com.smarttesting.platform.entity.TestCase;
import com.smarttesting.platform.entity.TestPlan;
import com.smarttesting.platform.mapper.TestCaseMapper;
import com.smarttesting.platform.mapper.TestPlanCaseMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 计划执行环境：计划配置了环境覆盖用例环境，未配置则沿用用例自身环境 */
@ExtendWith(MockitoExtension.class)
class PlanExecutionConfigTest {

    @Mock private TestPlanService testPlanService;
    @Mock private CaseExecutionService caseExecutionService;
    @Mock private TestPlanCaseMapper testPlanCaseMapper;
    @Mock private TestCaseMapper testCaseMapper;
    @Mock private ExecutionDispatcher executionDispatcher;
    @Mock private ExecutionReportService executionReportService;
    @Mock private PlanReportService planReportService;
    @Mock private EnvironmentService environmentService;

    @InjectMocks
    private PlanExecutionService service;

    private TestPlan plan(String config) {
        TestPlan plan = new TestPlan();
        plan.setId("plan-1");
        plan.setName("计划");
        plan.setProjectId("p1");
        plan.setExecutionConfig(config);
        return plan;
    }

    private TestCase testCase() {
        TestCase tc = new TestCase();
        tc.setId("case-1");
        tc.setName("用例1");
        tc.setProjectId("p1");
        tc.setEnvironmentId("env-case");
        return tc;
    }

    @Test
    @DisplayName("计划配置了执行环境：计划报告与用例报告均使用计划环境")
    void planEnvironmentOverridesCaseEnvironment() {
        PlanReport created = new PlanReport();
        created.setId(10L);
        when(planReportService.createPlanReport(any(), eq("b1"), eq(7L), eq("manual"), eq("env-plan"), eq(1)))
                .thenReturn(created);
        when(testCaseMapper.selectById("case-1")).thenReturn(testCase());
        Environment env = new Environment();
        env.setId("env-plan");
        when(environmentService.resolveForCase("p1", "env-plan", "env-case")).thenReturn(env);

        service.preparePlanExecution(plan("{\"environmentId\":\"env-plan\"}"), "b1", 7L, null, "manual", List.of("case-1"));

        ArgumentCaptor<TestCase> tcCaptor = ArgumentCaptor.forClass(TestCase.class);
        verify(executionReportService).createCaseReport(tcCaptor.capture(), eq(7L), eq("manual"),
                eq("env-plan"), eq(10L), eq("b1"), eq("pending"), eq("{\"environmentId\":\"env-plan\"}"));
    }

    @Test
    @DisplayName("计划未配置执行环境：沿用用例自己的执行环境")
    void planWithoutEnvironmentUsesCaseEnvironment() {
        PlanReport created = new PlanReport();
        created.setId(11L);
        when(planReportService.createPlanReport(any(), eq("b2"), eq(7L), eq("manual"), eq(null), eq(1)))
                .thenReturn(created);
        when(testCaseMapper.selectById("case-1")).thenReturn(testCase());
        Environment env = new Environment();
        env.setId("env-case");
        when(environmentService.resolveForCase("p1", null, "env-case")).thenReturn(env);

        service.preparePlanExecution(plan("{\"headless\":true}"), "b2", 7L, null, "manual", List.of("case-1"));

        verify(executionReportService).createCaseReport(any(TestCase.class), eq(7L), eq("manual"),
                eq("env-case"), eq(11L), eq("b2"), eq("pending"), eq("{\"headless\":true}"));
    }
}
