package com.smarttesting.platform.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.smarttesting.platform.entity.PlanReport;
import org.apache.ibatis.annotations.Mapper;

/**
 * 测试计划报告 Mapper
 */
@Mapper
public interface PlanReportMapper extends BaseMapper<PlanReport> {
}
