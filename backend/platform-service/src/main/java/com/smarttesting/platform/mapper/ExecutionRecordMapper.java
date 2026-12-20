package com.smarttesting.platform.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.smarttesting.platform.entity.ExecutionRecord;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

/**
 * 执行记录 Mapper
 */
@Mapper
public interface ExecutionRecordMapper extends BaseMapper<ExecutionRecord> {

    /**
     * 查询所有 RUNNING 状态的执行记录
     */
    @Select("SELECT * FROM execution_record WHERE status = 'RUNNING' AND job_id IS NULL")
    List<ExecutionRecord> selectRunningRecords();

    /**
     * 根据 executionId 查询记录
     */
    @Select("SELECT * FROM execution_record WHERE execution_id = #{executionId} LIMIT 1")
    ExecutionRecord selectByExecutionId(@Param("executionId") String executionId);

    /**
     * 根据 caseId 查询最新执行记录
     */
    @Select("SELECT * FROM execution_record WHERE case_id = #{caseId} ORDER BY created_at DESC LIMIT 1")
    ExecutionRecord selectLatestByCaseId(@Param("caseId") String caseId);

    /**
     * 根据 batchId 查询所有执行记录
     */
    @Select("SELECT * FROM execution_record WHERE batch_id = #{batchId} ORDER BY created_at ASC")
    List<ExecutionRecord> selectByBatchId(@Param("batchId") String batchId);

    /**
     * 根据 batchId 查询尚未到终态的记录数（含平台节点链路排队中的 PENDING）
     */
    @Select("SELECT COUNT(*) FROM execution_record WHERE batch_id = #{batchId} AND status IN ('RUNNING', 'PENDING')")
    int countRunningByBatchId(@Param("batchId") String batchId);

    /**
     * 最近 24 小时内带批次 ID 的记录涉及的批次（批次收尾扫描用）
     */
    @Select("SELECT DISTINCT batch_id FROM execution_record WHERE batch_id IS NOT NULL AND created_at >= #{since}")
    List<String> selectRecentBatchIds(@Param("since") java.time.LocalDateTime since);

    /**
     * 平台节点链路上仍未到终态的记录（无执行机地址，状态由平台账本维护）
     */
    @Select("SELECT * FROM execution_record WHERE job_id = #{jobId} AND status IN ('PENDING', 'RUNNING') ORDER BY id ASC")
    List<ExecutionRecord> selectUnfinishedByJobId(@Param("jobId") String jobId);

    /**
     * 作业内未到终态的记录中最早的一条（即当前正在执行的那条）
     */
    @Select("SELECT * FROM execution_record WHERE job_id = #{jobId} AND status IN ('PENDING', 'RUNNING') ORDER BY id ASC LIMIT 1")
    ExecutionRecord selectFirstUnfinishedByJobId(@Param("jobId") String jobId);

    /**
     * 作业内排在某条记录之前且未到终态的记录数（同一作业内串行执行，即该用例前面还有几条在等）
     */
    @Select("SELECT COUNT(*) FROM execution_record WHERE job_id = #{jobId} AND id < #{recordId} AND status IN ('PENDING', 'RUNNING')")
    int countUnfinishedBefore(@Param("jobId") String jobId, @Param("recordId") Long recordId);

    /** 作业被领取时，把节点 ID 记到账本的各条记录上 */
    @Update("UPDATE execution_record SET node_id = #{nodeId}, updated_at = #{now} WHERE job_id = #{jobId} AND node_id IS NULL")
    int setNodeIdByJobId(@Param("jobId") String jobId, @Param("nodeId") String nodeId, @Param("now") java.time.LocalDateTime now);

    /**
     * 回调落账：按 executionId 写入终态与耗时；记录已是终态时不回退（返回 0）。
     * 排队中的平台节点记录不会收到结果回调，这里不限定 PENDING。
     */
    @Update("UPDATE execution_record SET status = #{status}, duration = COALESCE(#{duration}, duration), updated_at = #{now} "
            + "WHERE execution_id = #{executionId} AND status IN ('PENDING', 'RUNNING')")
    int finishByExecutionId(@Param("executionId") String executionId, @Param("status") String status, @Param("duration") Long duration,
                            @Param("now") java.time.LocalDateTime now);

    /** 执行端 started 回调：把执行记录置为 RUNNING（仅未终态记录） */
    @Update("UPDATE execution_record SET status = 'RUNNING', updated_at = #{now} WHERE execution_id = #{executionId} AND status IN ('PENDING', 'RUNNING')")
    int markRunningByExecutionId(@Param("executionId") String executionId, @Param("now") java.time.LocalDateTime now);

    /** 作业结束时，把仍未到终态的记录置为指定状态 */
    @Update("UPDATE execution_record SET status = #{status}, updated_at = #{now} WHERE job_id = #{jobId} AND status IN ('PENDING', 'RUNNING')")
    int finishUnfinishedByJobId(@Param("jobId") String jobId, @Param("status") String status, @Param("now") java.time.LocalDateTime now);
}
