package com.smarttesting.platform.service;

import com.smarttesting.platform.entity.ExecutionJob;
import com.smarttesting.platform.entity.ExecutionRecord;
import com.smarttesting.platform.entity.Report;
import com.smarttesting.platform.mapper.ExecutionRecordMapper;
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
 * 取消成功后立即收敛报告为 cancel，并把当前未完成步骤置 error（用户已取消）。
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
    private ExecutionJobStateService executionJobStateService;

    @Resource
    private ExecuteServiceGateway executeServiceGateway;

    public void cancel(Long reportId) {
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
        if (record == null) {
            throw new IllegalStateException("未找到执行任务，可能已结束或尚未开始");
        }

        if (record.getJobId() != null && !record.getJobId().isBlank()) {
            ExecutionJob job = executionJobStateService.cancel(record.getJobId());
            if (job == null) {
                throw new IllegalStateException("执行作业不存在");
            }
            log.info("[ReportCancel] 平台节点作业已登记取消: reportId={}, executionId={}, jobId={}",
                    reportId, executionId, record.getJobId());
        } else {
            String url = record.getExecuteServiceUrl();
            if (url == null || url.isBlank()) {
                throw new IllegalStateException("执行机地址缺失，无法停止");
            }
            Map<?, ?> result;
            try {
                result = executeServiceGateway.cancel(url, record.getExecutionId());
            } catch (RestClientResponseException e) {
                log.warn("[ReportCancel] 执行机拒绝取消: reportId={}, executionId={}, status={}, body={}",
                        reportId, executionId, e.getRawStatusCode(), e.getResponseBodyAsString());
                if (e.getRawStatusCode() >= 400 && e.getRawStatusCode() < 500) {
                    throw new IllegalStateException("执行机任务已结束或无法停止");
                }
                throw new IllegalStateException("执行机取消失败: HTTP " + e.getRawStatusCode());
            } catch (ResourceAccessException e) {
                log.warn("[ReportCancel] 执行机不可达: reportId={}, executionId={}, err={}", reportId, executionId, e.getMessage());
                throw new IllegalStateException("执行机不可达，无法停止");
            }
            if (result != null && Boolean.FALSE.equals(result.get("success"))) {
                Object message = result.get("message");
                throw new IllegalStateException(message != null ? String.valueOf(message) : "执行机拒绝取消");
            }
            log.info("[ReportCancel] 本地执行机任务已发送取消: reportId={}, executionId={}, url={}", reportId, executionId, url);
        }

        LocalDateTime now = LocalDateTime.now();
        executionReportService.cancelReport(reportId, now);
        reportStepService.markCurrentStepCancelled(reportId, "用户已取消");
    }
}
