package com.smarttesting.platform.controller;

import com.smarttesting.platform.entity.TestCase;
import com.smarttesting.platform.mapper.ExecutionRecordMapper;
import com.smarttesting.platform.service.ExecutionReportService;
import com.smarttesting.platform.service.TestCaseService;
import com.smarttesting.platform.model.ExecutionCallbackRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.ResponseEntity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 执行结果回调落账单测（design D8）：首次回调把账本置为终态并记录耗时；重复回调由带状态条件的 UPDATE 保证不回退。
 */
@ExtendWith(MockitoExtension.class)
class ExecutionCallbackLedgerTest {

    @Mock
    private TestCaseService testCaseService;

    @Mock
    private ExecutionReportService executionReportService;

    @Mock
    private ExecutionRecordMapper executionRecordMapper;

    @InjectMocks
    private ExecutionCallbackController controller;

    private static ExecutionCallbackRequest callback(String status, Long duration) {
        ExecutionCallbackRequest body = new ExecutionCallbackRequest();
        body.setCaseId("case-1");
        body.setExecutionId("exec-1");
        body.setStatus(status);
        body.setDuration(duration);
        return body;
    }

    @Test
    @DisplayName("U6-首次回调：账本置为 SUCCESS 并记录耗时，同时写入报告与用例状态")
    void firstCallbackUpdatesLedger() {
        TestCase testCase = new TestCase();
        testCase.setId("case-1");
        testCase.setName("查询");
        when(testCaseService.getById("case-1")).thenReturn(testCase);
        when(executionRecordMapper.finishByExecutionId(eq("exec-1"), eq("SUCCESS"), eq(3210L), any())).thenReturn(1);

        ResponseEntity<?> resp = controller.onExecutionResult(callback("COMPLETED", 3210L));

        assertThat(resp.getStatusCode().is2xxSuccessful()).isTrue();
        verify(executionReportService).upsertSingleReport(any(), eq("exec-1"));
        verify(executionRecordMapper).finishByExecutionId(eq("exec-1"), eq("SUCCESS"), eq(3210L), any());
        assertThat(testCase.getStatus()).isEqualTo("SUCCESS");
    }

    @Test
    @DisplayName("U6-回调状态归一：FAILED / CANCELLED / ERROR 落账均为 FAILED")
    void failureStatusesMapToFailed() {
        when(testCaseService.getById("case-1")).thenReturn(null);
        when(executionRecordMapper.finishByExecutionId(anyString(), anyString(), anyLong(), any())).thenReturn(1);

        controller.onExecutionResult(callback("ERROR", 10L));
        controller.onExecutionResult(callback("CANCELLED", 10L));

        verify(executionRecordMapper, org.mockito.Mockito.times(2)).finishByExecutionId(eq("exec-1"), eq("FAILED"), eq(10L), any());
    }

    @Test
    @DisplayName("U6-重复回调：仍走同一条带状态条件的落账语句；记录已是终态时该语句返回 0，账本不回退")
    void repeatedCallbackDoesNotRegress() {
        when(testCaseService.getById("case-1")).thenReturn(null);
        // 记录已是 SUCCESS：条件更新不再命中
        when(executionRecordMapper.finishByExecutionId(eq("exec-1"), eq("FAILED"), eq(5L), any())).thenReturn(0);

        controller.onExecutionResult(callback("FAILED", 5L));

        // 落账语句只在记录处于 PENDING / RUNNING 时才会改写（见 ExecutionRecordMapper.finishByExecutionId）
        verify(executionRecordMapper).finishByExecutionId(eq("exec-1"), eq("FAILED"), eq(5L), any());
    }

    @Test
    @DisplayName("报告写入失败时返回 500，不影响后续重试")
    void reportFailureReturns500() {
        when(testCaseService.getById("case-1")).thenReturn(null);
        org.mockito.Mockito.doThrow(new RuntimeException("db down"))
                .when(executionReportService).upsertSingleReport(any(), eq("exec-1"));

        ResponseEntity<?> resp = controller.onExecutionResult(callback("COMPLETED", 1L));

        assertThat(resp.getStatusCodeValue()).isEqualTo(500);
        verify(executionRecordMapper, never()).finishByExecutionId(anyString(), anyString(), anyLong(), any());
    }
}
