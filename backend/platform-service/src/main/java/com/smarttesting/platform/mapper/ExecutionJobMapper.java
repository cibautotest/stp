package com.smarttesting.platform.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.smarttesting.platform.entity.ExecutionJob;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 平台侧执行作业 Mapper。
 * 领取与终态写入都用带状态条件的 UPDATE，保证多节点并发领取同一作业时只有一个成功。
 */
@Mapper
public interface ExecutionJobMapper extends BaseMapper<ExecutionJob> {

    /** 已封口、等待领取的作业，按入队时间先后 */
    @Select("SELECT * FROM execution_jobs WHERE status = 'QUEUED' AND sealed = 1 ORDER BY created_at ASC, id ASC LIMIT #{limit}")
    List<ExecutionJob> selectClaimable(@Param("limit") int limit);

    /** 排在某作业之前的排队作业数 */
    @Select("SELECT COUNT(*) FROM execution_jobs WHERE status = 'QUEUED' AND sealed = 1 AND created_at < #{createdAt}")
    int countQueuedBefore(@Param("createdAt") LocalDateTime createdAt);

    /** 节点上尚未到终态的作业 */
    @Select("SELECT * FROM execution_jobs WHERE node_id = #{nodeId} AND status IN ('DISPATCHED', 'RUNNING')")
    List<ExecutionJob> selectActiveByNode(@Param("nodeId") String nodeId);

    /**
     * 把 QUEUED 的作业置为已派发；返回 0 表示已被其他节点领走。
     * 时间一律由平台传入：数据库会话时区可能与平台不一致，不能用 NOW()（对账要用它与平台当前时间比较）。
     */
    @Update("UPDATE execution_jobs SET status = 'DISPATCHED', node_id = #{nodeId}, dispatched_at = #{dispatchedAt}, missed_heartbeats = 0 "
            + "WHERE id = #{jobId} AND status = 'QUEUED' AND sealed = 1")
    int markDispatched(@Param("jobId") String jobId, @Param("nodeId") String nodeId, @Param("dispatchedAt") LocalDateTime dispatchedAt);

    /** 已派发但长时间未启动的作业回到队列（对账） */
    @Update("UPDATE execution_jobs SET status = 'QUEUED', node_id = NULL, dispatched_at = NULL, missed_heartbeats = 0 "
            + "WHERE id = #{jobId} AND status = 'DISPATCHED'")
    int requeue(@Param("jobId") String jobId);

    /** 所有未到终态的作业（对账扫描用） */
    @Select("SELECT * FROM execution_jobs WHERE status IN ('QUEUED', 'DISPATCHED', 'RUNNING') ORDER BY created_at ASC")
    List<ExecutionJob> selectUnfinished();

    @Select("SELECT * FROM execution_jobs WHERE id = #{jobId}")
    ExecutionJob selectByIdPlain(@Param("jobId") String jobId);

    /** 写入终态；已是终态时不覆盖（返回 0） */
    @Update("UPDATE execution_jobs SET status = #{status}, error = #{error}, finished_at = #{finishedAt} "
            + "WHERE id = #{jobId} AND status IN ('QUEUED', 'DISPATCHED', 'RUNNING')")
    int finish(@Param("jobId") String jobId, @Param("status") String status, @Param("error") String error,
               @Param("finishedAt") LocalDateTime finishedAt);

    @Select("SELECT COUNT(*) FROM execution_jobs WHERE id = #{jobId} AND status = 'QUEUED' AND cancel_requested = 1")
    int countQueuedCancelRequested(@Param("jobId") String jobId);
}
