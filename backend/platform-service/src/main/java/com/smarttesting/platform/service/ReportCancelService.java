package com.smarttesting.platform.service;

import com.smarttesting.platform.entity.ExecutionJob;
import com.smarttesting.platform.entity.ExecutionRecord;
import com.smarttesting.platform.entity.Report;
import com.smarttesting.platform.entity.TestCase;
import com.smarttesting.platform.mapper.ExecutionRecordMapper;
import com.smarttesting.platform.mapper.TestCaseMapper;
import com.smarttesting.platform.util.ReportConstants;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.client.ResourceAccessException;

import javax.annotation.Resource;
import java.time.LocalDateTime;
import java.util.Map;

/**
 * 报告停止服务：统一按报告关联的执行记录分发取消。
 * - 平台节点作业：ExecutionJobStateService.cancel（心跳下发节点杀容器）；
 * - 本地执行机：转发执行引擎 POST /execute/{executionId}/cancel；
 * 通知执行端属于尽力而为：即使执行机不可达/已结束/拒绝取消，也始终收敛报告、执行记录与用例状态，
 * 避免用例永久停留在“执行中”。
 */
@Service
public class ReportCancelService {

    private static final Logger log = LoggerFactory.getLogger(ReportCancelService.class);

    @Resource
    private ExecutionReportService executionReportService;

    @Resource
    private ReportStepService reportStepService;

    @Resource
    private ExecutionRecordMapper executionRecordMapper;

    @Resource
    private TestCaseMapper testCaseMapper;

    @Resource
    private ExecutionJobStateService executionJobStateService;

    @Resource
    private ExecuteServiceGateway executeServiceGateway;

    /**
     * 停止报告执行，始终把报告/执行记录/用例状态收敛为终态。
     *
     * @return 通知执行端失败时的提示信息（成功通知或无需提示时为 null）
     */
    public String cancel(Long reportId) {
        Report report = executionReportService.findById(reportId);
        if (report == null) {
            throw new IllegalArgumentException("报告不存在");
        }
        if (ReportConstants.isTerminal(report.getStatus())) {
            throw new IllegalStateException("报告已结束，无需停止");
        }
        String executionId = report.getExecutionId();
        ExecutionRecord record = executionId == null || executionId.isBlank()
                ? null : executionRecordMapper.selectByExecutionId(executionId);
        String warning = notifyExecutionToStop(reportId, executionId, record);

        LocalDateTime now = LocalDateTime.now();
        executionReportService.cancelReport(reportId, now);
        reportStepService.markCurrentStepCancelled(reportId, "用户已取消");
        finishLedgerAndCase(report, record, now);
        return warning;
    }

    /** 尽力通知执行端停止；任何失败只记录告警并返回提示，不阻断状态收敛 */
    private String notifyExecutionToStop(Long reportId, String executionId, ExecutionRecord record) {
        if (record == null) {
            log.warn("[ReportCancel] 未找到执行记录，直接收敛状态: reportId={}, executionId={}", reportId, executionId);
            return "未找到执行任务，已直接结束执行状态";
        }
        if (record.getJobId() != null && !record.getJobId().isBlank()) {
            try {
                ExecutionJob job = executionJobStateService.cancel(record.getJobId());
                if (job == null) {
                    log.warn("[ReportCancel] 执行作业不存在，直接收敛状态: reportId={}, executionId={}, jobId={}",
                            reportId, executionId, record.getJobId());
                    return "执行作业不存在，已直接结束执行状态";
                }
                log.info("[ReportCancel] 平台节点作业已登记取消: reportId={}, executionId={}, jobId={}",
                        reportId, executionId, record.getJobId());
                return null;
            } catch (Exception e) {
                log.warn("[ReportCancel] 通知平台节点取消失败（继续收敛状态）: reportId={}, executionId={}, jobId={}, err={}",
                        reportId, executionId, record.getJobId(), e.getMessage());
                return "通知执行节点取消失败，已直接结束执行状态";
            }
        }
        String url = record.getExecuteServiceUrl();
        if (url == null || url.isBlank()) {
            log.warn("[ReportCancel] 执行机地址缺失，直接收敛状态: reportId={}, executionId={}", reportId, executionId);
            return "执行机地址缺失，已直接结束执行状态";
        }
        try {
            Map<?, ?> result = executeServiceGateway.cancel(url, record.getExecutionId());
            if (result != null && Boolean.FALSE.equals(result.get("success"))) {
                Object message = result.get("message");
                // 执行机返回已结束/不存在等结果时视为正常收敛，不再向用户提示错误
                log.info("[ReportCancel] 执行机返回无法取消，按已结束收敛: reportId={}, executionId={}, message={}",
                        reportId, executionId, message);
                return null;
            }
            log.info("[ReportCancel] 本地执行机任务已发送取消: reportId={}, executionId={}, url={}", reportId, executionId, url);
            return null;
        } catch (RestClientResponseException e) {
            if (e.getRawStatusCode() >= 400 && e.getRawStatusCode() < 500) {
                log.info("[ReportCancel] 执行机任务已结束或不存在，按已结束收敛: reportId={}, executionId={}, status={}",
                        reportId, executionId, e.getRawStatusCode());
                return null;
            }
            log.warn("[ReportCancel] 执行机取消返回异常（继续收敛状态）: reportId={}, executionId={}, status={}, body={}",
                    reportId, executionId, e.getRawStatusCode(), e.getResponseBodyAsString());
            return "执行机取消失败，已直接结束执行状态";
        } catch (ResourceAccessException e) {
            log.warn("[ReportCancel] 执行机不可达（继续收敛状态）: reportId={}, executionId={}, err={}",
                    reportId, executionId, e.getMessage());
            return "执行机不可达，已直接结束执行状态";
        } catch (Exception e) {
            log.warn("[ReportCancel] 通知执行机取消失败（继续收敛状态）: reportId={}, executionId={}, err={}",
                    reportId, executionId, e.getMessage());
            return "通知执行机取消失败，已直接结束执行状态";
        }
    }

    /** 收敛执行账本与用例状态（执行记录置 FAILED、用例置 FAILED），避免一直显示执行中 */
    private void finishLedgerAndCase(Report report, ExecutionRecord record, LocalDateTime now) {
        String executionId = report.getExecutionId() != null && !report.getExecutionId().isBlank()
                ? report.getExecutionId() : (record != null ? record.getExecutionId() : null);
        if (executionId != null && !executionId.isBlank()) {
            executionRecordMapper.finishByExecutionId(executionId, "FAILED", null, now);
        }
        String caseId = report.getCaseId();
        if ((caseId == null || caseId.isBlank()) && record != null) caseId = record.getCaseId();
        if (caseId == null || caseId.isBlank()) return;
        TestCase testCase = testCaseMapper.selectById(caseId);
        if (testCase != null) {
            testCase.setStatus("FAILED");
            testCase.setExecutedAt(now);
            testCaseMapper.updateById(testCase);
        }
    }
}
