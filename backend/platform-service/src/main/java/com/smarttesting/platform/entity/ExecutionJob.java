package com.smarttesting.platform.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 平台侧执行作业（一个执行单元 = 一次容器运行）
 */
@Data
@Schema(description = "平台侧执行作业")
@TableName("execution_jobs")
public class ExecutionJob {

    public static final String STATUS_QUEUED = "QUEUED";
    public static final String STATUS_DISPATCHED = "DISPATCHED";
    public static final String STATUS_RUNNING = "RUNNING";
    public static final String STATUS_SUCCESS = "SUCCESS";
    public static final String STATUS_FAILED = "FAILED";
    public static final String STATUS_CANCELLED = "CANCELLED";

    @TableId(type = IdType.INPUT)
    @Schema(description = "作业ID，平台生成")
    private String id;

    @Schema(description = "触发类型: SINGLE/DEBUG/CREATE_AND_EXECUTE/BATCH/PLAN")
    private String triggerType;

    @Schema(description = "批次ID")
    private String batchId;

    @Schema(description = "测试计划ID")
    private String planId;

    @Schema(description = "所属项目ID")
    private String projectId;

    @Schema(description = "发起用户ID")
    private Long userId;

    @Schema(description = "作业状态: QUEUED/DISPATCHED/RUNNING/SUCCESS/FAILED/CANCELLED")
    private String status;

    @Schema(description = "是否已封口（封口后才能被节点领取）")
    private Integer sealed;

    @Schema(description = "领取该作业的执行节点ID")
    private String nodeId;

    @Schema(description = "入队时的引擎镜像地址")
    private String engineVersion;

    @Schema(description = "作业内用例数")
    private Integer itemCount;

    @Schema(description = "批次期望完成的用例总数")
    private Integer expectedTotal;

    @Schema(description = "最大运行时长（秒）")
    private Integer maxRuntimeSec;

    @Schema(description = "节点在线但未上报本作业的连续心跳次数")
    private Integer missedHeartbeats;

    @Schema(description = "是否已请求取消")
    private Integer cancelRequested;

    @Schema(description = "作业级错误原因")
    private String error;

    @Schema(description = "合并报告在平台的文件标识")
    private String mergedReportId;

    @Schema(description = "入队时间")
    private LocalDateTime createdAt;

    @Schema(description = "被节点领取的时间")
    private LocalDateTime dispatchedAt;

    @Schema(description = "节点上报 STARTED 的时间")
    private LocalDateTime startedAt;

    @Schema(description = "到达终态的时间")
    private LocalDateTime finishedAt;

    /** 是否仍在节点上运行（未到终态） */
    public boolean isActive() {
        return STATUS_DISPATCHED.equals(status) || STATUS_RUNNING.equals(status);
    }

    /** 是否已到终态 */
    public boolean isTerminal() {
        return STATUS_SUCCESS.equals(status) || STATUS_FAILED.equals(status) || STATUS_CANCELLED.equals(status);
    }
}
