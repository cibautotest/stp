package com.smarttesting.platform.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.smarttesting.platform.entity.Environment;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface EnvironmentMapper extends BaseMapper<Environment> {
}
