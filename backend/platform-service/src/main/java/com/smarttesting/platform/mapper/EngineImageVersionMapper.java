package com.smarttesting.platform.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.smarttesting.platform.entity.EngineImageVersion;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Update;

/** 执行引擎镜像版本 Mapper */
@Mapper
public interface EngineImageVersionMapper extends BaseMapper<EngineImageVersion> {

    /** 取消当前版本（发布新版本前调用） */
    @Update("UPDATE engine_image_versions SET is_current = 0 WHERE is_current = 1")
    int clearCurrent();
}
