package com.smarttesting.platform.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.smarttesting.platform.entity.ScheduledTaskRun;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 定时任务运行实例 Mapper
 */
@Mapper
public interface ScheduledTaskRunMapper extends BaseMapper<ScheduledTaskRun> {

    /**
     * 查询某任务仍在运行中的实例（用于重叠跳过判定）
     */
    @Select("SELECT * FROM scheduled_task_run WHERE task_id = #{taskId} AND status = 'RUNNING' ORDER BY trigger_time DESC LIMIT 1")
    ScheduledTaskRun selectRunningByTaskId(@Param("taskId") String taskId);

    /**
     * 查询某任务最近 N 次运行实例
     */
    @Select("SELECT * FROM scheduled_task_run WHERE task_id = #{taskId} ORDER BY trigger_time DESC, id DESC LIMIT #{limit}")
    List<ScheduledTaskRun> selectRecentByTaskId(@Param("taskId") String taskId, @Param("limit") int limit);

    /**
     * 查询所有运行中实例（首页看板）
     */
    @Select("SELECT * FROM scheduled_task_run WHERE status = 'RUNNING' ORDER BY trigger_time DESC LIMIT #{limit}")
    List<ScheduledTaskRun> selectAllRunning(@Param("limit") int limit);

    /**
     * 查询指定时间之后失败/跳过的实例（首页看板）
     */
    @Select("SELECT * FROM scheduled_task_run WHERE status IN ('FAILED','SKIPPED','NO_CASES') "
            + "AND trigger_time >= #{since} ORDER BY trigger_time DESC LIMIT #{limit}")
    List<ScheduledTaskRun> selectRecentFailed(@Param("since") LocalDateTime since, @Param("limit") int limit);
}
