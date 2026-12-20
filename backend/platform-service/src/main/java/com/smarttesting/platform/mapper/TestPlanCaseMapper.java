package com.smarttesting.platform.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.smarttesting.platform.entity.TestCase;
import com.smarttesting.platform.entity.TestPlanCase;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.Collection;
import java.util.List;

@Mapper
public interface TestPlanCaseMapper extends BaseMapper<TestPlanCase> {

    /**
     * 按 planId + sort_order 升序查 caseId 列表
     */
    @Select("SELECT case_id FROM test_plan_cases WHERE plan_id = #{planId} ORDER BY sort_order ASC")
    List<String> selectCaseIdsByPlanId(@Param("planId") String planId);

    /**
     * 计划已关联用例分页（按关联顺序），支持目录（含子孙）与名称模糊搜索
     */
    @Select("<script>" +
            "SELECT tc.* FROM test_plan_cases tpc JOIN test_cases tc ON tc.id = tpc.case_id AND tc.deleted = 0 " +
            "WHERE tpc.plan_id = #{planId} " +
            "<if test='directoryIds != null and directoryIds.size() > 0'>" +
            "AND tc.directory_id IN <foreach collection='directoryIds' item='dirId' open='(' separator=',' close=')'>#{dirId}</foreach> " +
            "</if>" +
            "<if test='keyword != null and keyword != \"\"'>" +
            "AND tc.name LIKE CONCAT('%', #{keyword}, '%') " +
            "</if>" +
            "ORDER BY tpc.sort_order ASC, tpc.id ASC" +
            "</script>")
    IPage<TestCase> selectPlanCasesPage(Page<TestCase> page,
                                        @Param("planId") String planId,
                                        @Param("directoryIds") Collection<String> directoryIds,
                                        @Param("keyword") String keyword);
}
