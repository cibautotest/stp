package com.smarttesting.platform.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.smarttesting.platform.entity.ExecutionJobItem;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/** 执行作业内用例项 Mapper */
@Mapper
public interface ExecutionJobItemMapper extends BaseMapper<ExecutionJobItem> {

    @Select("SELECT * FROM execution_job_items WHERE job_id = #{jobId} ORDER BY seq ASC")
    List<ExecutionJobItem> selectByJobId(@Param("jobId") String jobId);

    @Select("SELECT * FROM execution_job_items WHERE execution_id = #{executionId} LIMIT 1")
    ExecutionJobItem selectByExecutionId(@Param("executionId") String executionId);
}
