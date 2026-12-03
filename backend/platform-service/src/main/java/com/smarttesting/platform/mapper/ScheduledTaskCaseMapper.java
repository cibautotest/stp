package com.smarttesting.platform.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.smarttesting.platform.entity.ScheduledTaskCase;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 定时任务-用例快照 Mapper
 */
@Mapper
public interface ScheduledTaskCaseMapper extends BaseMapper<ScheduledTaskCase> {

    /**
     * 按 taskId + sort_order 升序查 caseId 列表
     */
    @Select("SELECT case_id FROM scheduled_task_cases WHERE task_id = #{taskId} ORDER BY sort_order ASC, id ASC")
    List<String> selectCaseIdsByTaskId(@Param("taskId") String taskId);
}
