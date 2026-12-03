package com.smarttesting.platform.service;

import com.smarttesting.platform.entity.Project;
import com.smarttesting.platform.entity.ScheduledTask;
import com.smarttesting.platform.entity.ScheduledTaskRun;
import com.smarttesting.platform.entity.TestCase;
import com.smarttesting.platform.mapper.ProjectMapper;
import com.smarttesting.platform.mapper.ScheduledTaskCaseMapper;
import com.smarttesting.platform.mapper.ScheduledTaskMapper;
import com.smarttesting.platform.mapper.ScheduledTaskRunMapper;
import com.smarttesting.platform.mapper.TestCaseMapper;
import com.smarttesting.platform.mapper.TestPlanCaseMapper;
import com.smarttesting.platform.mapper.TestPlanMapper;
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
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * ScheduledTaskTriggerService 单测
 * 覆盖点：禁用任务不触发、上一轮未结束则跳过并留痕、用例全被删除记 NO_CASES、正常提交走批次。
 */
@ExtendWith(MockitoExtension.class)
class ScheduledTaskTriggerServiceTest {

    private static final String TASK_ID = "task-1";
    private static final String PROJECT_ID = "project-1";

    @InjectMocks
    private ScheduledTaskTriggerService service;

    @Mock
    private ScheduledTaskMapper scheduledTaskMapper;

    @Mock
    private ScheduledTaskCaseMapper scheduledTaskCaseMapper;

    @Mock
    private ScheduledTaskRunMapper scheduledTaskRunMapper;

    @Mock
    private TestPlanMapper testPlanMapper;

    @Mock
    private TestPlanCaseMapper testPlanCaseMapper;

    @Mock
    private TestCaseMapper testCaseMapper;

    @Mock
    private ProjectMapper projectMapper;

    @Mock
    private ExecuteServiceUrlResolver executeServiceUrlResolver;

    @Mock
    private CaseExecutionService caseExecutionService;

    @Mock
    private ScheduledTaskRunWatcher scheduledTaskRunWatcher;

    @Mock
    private ScheduledTaskQuartzSyncService scheduledTaskQuartzSyncService;

    private ScheduledTask caseTask(boolean enabled) {
        ScheduledTask task = new ScheduledTask();
        task.setId(TASK_ID);
        task.setProjectId(PROJECT_ID);
        task.setName("每日用例集回归");
        task.setTargetType("CASE");
        task.setCronExpression("0 2 * * *");
        task.setEnabled(enabled);
        return task;
    }

    private TestCase testCase(String id) {
        TestCase testCase = new TestCase();
        testCase.setId(id);
        testCase.setProjectId(PROJECT_ID);
        testCase.setName("用例" + id);
        return testCase;
    }

    @Test
    @DisplayName("任务被禁用时直接返回 null，不产生运行实例")
    void disabledTaskIsNotTriggered() {
        when(scheduledTaskMapper.selectById(TASK_ID)).thenReturn(caseTask(false));

        ScheduledTaskRun run = service.trigger(TASK_ID, ScheduledTaskTriggerService.SOURCE_CRON);

        assertThat(run).isNull();
        verifyNoInteractions(scheduledTaskRunMapper, caseExecutionService);
    }

    @Test
    @DisplayName("上一轮仍在运行 → 本次跳过并写入 SKIPPED 运行实例")
    void skipWhenPreviousRunStillRunning() {
        ScheduledTask task = caseTask(true);
        ScheduledTaskRun running = new ScheduledTaskRun();
        running.setId("run-old");
        running.setTaskId(TASK_ID);
        running.setBatchId("batch-old");
        running.setStatus("RUNNING");

        when(scheduledTaskMapper.selectById(TASK_ID)).thenReturn(task);
        when(scheduledTaskRunMapper.selectRunningByTaskId(TASK_ID)).thenReturn(running);

        ScheduledTaskRun run = service.trigger(TASK_ID, ScheduledTaskTriggerService.SOURCE_CRON);

        assertThat(run).isNotNull();
        assertThat(run.getStatus()).isEqualTo("SKIPPED");
        assertThat(run.getErrorMessage()).contains("batch-old");
        verify(scheduledTaskRunMapper).insert(any(ScheduledTaskRun.class));
        verify(caseExecutionService, never()).execute(anyString(), any(), any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("用例全部被删除 → NO_CASES，不提交任何执行")
    void noCasesWhenAllDeleted() {
        when(scheduledTaskMapper.selectById(TASK_ID)).thenReturn(caseTask(true));
        when(scheduledTaskRunMapper.selectRunningByTaskId(TASK_ID)).thenReturn(null);
        when(projectMapper.selectById(PROJECT_ID)).thenReturn(new Project());
        when(scheduledTaskCaseMapper.selectCaseIdsByTaskId(TASK_ID)).thenReturn(List.of("c1", "c2"));
        when(testCaseMapper.selectBatchIds(any())).thenReturn(List.of());

        ScheduledTaskRun run = service.trigger(TASK_ID, ScheduledTaskTriggerService.SOURCE_CRON);

        assertThat(run).isNotNull();
        assertThat(run.getStatus()).isEqualTo("NO_CASES");
        assertThat(run.getErrorMessage()).contains("已剔除 2 条已删除用例");
        verify(caseExecutionService, never()).execute(anyString(), any(), any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("正常触发：剔除已删除用例后按批次提交剩余用例并交给 watcher 收口")
    void submitRemainingCasesAsBatch() {
        when(scheduledTaskMapper.selectById(TASK_ID)).thenReturn(caseTask(true));
        when(scheduledTaskRunMapper.selectRunningByTaskId(TASK_ID)).thenReturn(null);
        when(projectMapper.selectById(PROJECT_ID)).thenReturn(new Project());
        when(scheduledTaskCaseMapper.selectCaseIdsByTaskId(TASK_ID)).thenReturn(List.of("c1", "c2", "c3"));
        when(testCaseMapper.selectBatchIds(any())).thenReturn(List.of(testCase("c1"), testCase("c3")));
        when(executeServiceUrlResolver.resolve(isNull(), eq(PROJECT_ID))).thenReturn("http://localhost:3001");
        when(caseExecutionService.execute(anyString(), any(), anyString(), any(), any(), any(), any()))
                .thenReturn("exec-1");

        ScheduledTaskRun run = service.trigger(TASK_ID, ScheduledTaskTriggerService.SOURCE_MANUAL);

        assertThat(run).isNotNull();
        assertThat(run.getStatus()).isEqualTo("RUNNING");
        assertThat(run.getTotalCases()).isEqualTo(2);
        assertThat(run.getBatchId()).isNotBlank();
        assertThat(run.getErrorMessage()).contains("已剔除 1 条已删除用例");
        verify(caseExecutionService, org.mockito.Mockito.times(2))
                .execute(anyString(), any(), eq(run.getBatchId()), eq(Boolean.TRUE), isNull(), isNull(), any());
        verify(scheduledTaskRunWatcher).watch(any(ScheduledTaskRun.class), eq("每日用例集回归"), isNull());
    }

    @Test
    @DisplayName("创建者执行机解析失败时回退项目级")
    void fallbackToProjectLevelExecuteService() {
        ScheduledTask task = caseTask(true);
        task.setOwnerUserId(9L);
        when(scheduledTaskMapper.selectById(TASK_ID)).thenReturn(task);
        when(scheduledTaskRunMapper.selectRunningByTaskId(TASK_ID)).thenReturn(null);
        when(projectMapper.selectById(PROJECT_ID)).thenReturn(new Project());
        when(scheduledTaskCaseMapper.selectCaseIdsByTaskId(TASK_ID)).thenReturn(List.of("c1"));
        when(testCaseMapper.selectBatchIds(any())).thenReturn(List.of(testCase("c1")));
        when(executeServiceUrlResolver.resolve(9L, PROJECT_ID))
                .thenThrow(new IllegalArgumentException("未配置执行机"));
        when(executeServiceUrlResolver.resolve(null, PROJECT_ID)).thenReturn("http://localhost:3001");
        when(caseExecutionService.execute(anyString(), any(), anyString(), any(), any(), any(), any()))
                .thenReturn("exec-1");

        ScheduledTaskRun run = service.trigger(TASK_ID, ScheduledTaskTriggerService.SOURCE_MANUAL);

        assertThat(run.getStatus()).isEqualTo("RUNNING");
        ArgumentCaptor<ScheduledTaskRun> captor = ArgumentCaptor.forClass(ScheduledTaskRun.class);
        verify(scheduledTaskRunMapper, org.mockito.Mockito.atLeastOnce()).insert(captor.capture());
        assertThat(captor.getAllValues()).isNotEmpty();
        verify(executeServiceUrlResolver).resolve(null, PROJECT_ID);
    }

    @Test
    @DisplayName("项目已删除 → FAILED 并自动禁用任务")
    void failAndDisableWhenProjectDeleted() {
        when(scheduledTaskMapper.selectById(TASK_ID)).thenReturn(caseTask(true));
        when(scheduledTaskRunMapper.selectRunningByTaskId(TASK_ID)).thenReturn(null);
        when(projectMapper.selectById(PROJECT_ID)).thenReturn(null);

        ScheduledTaskRun run = service.trigger(TASK_ID, ScheduledTaskTriggerService.SOURCE_CRON);

        assertThat(run.getStatus()).isEqualTo("FAILED");
        assertThat(run.getErrorMessage()).contains("项目已删除");
        verify(scheduledTaskQuartzSyncService).remove(TASK_ID);
    }
}
