package com.smarttesting.platform.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.smarttesting.platform.entity.ReportStep;
import org.apache.ibatis.annotations.Mapper;

/**
 * 报告步骤执行记录 Mapper
 */
@Mapper
public interface ReportStepMapper extends BaseMapper<ReportStep> {
}
