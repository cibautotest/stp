package com.smarttesting.platform.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.smarttesting.platform.entity.TestCase;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.Collection;

/**
 * 测试用例 Mapper
 */
@Mapper
public interface TestCaseMapper extends BaseMapper<TestCase> {

    /** 记录用例最近一次执行（单条/创建即执行/批量）的报告ID */
    @Update("UPDATE test_cases SET last_report_id = #{reportId} WHERE id = #{caseId}")
    int updateLastReportId(@Param("caseId") String caseId, @Param("reportId") Long reportId);

    /**
     * 项目下尚未关联到指定计划的用例分页，支持目录（含子孙）与名称模糊搜索
     */
    @Select("<script>" +
            "SELECT tc.* FROM test_cases tc " +
            "WHERE tc.deleted = 0 AND tc.project_id = #{projectId} " +
            "AND NOT EXISTS (SELECT 1 FROM test_plan_cases tpc WHERE tpc.plan_id = #{planId} AND tpc.case_id = tc.id) " +
            "<if test='directoryIds != null and directoryIds.size() > 0'>" +
            "AND tc.directory_id IN <foreach collection='directoryIds' item='dirId' open='(' separator=',' close=')'>#{dirId}</foreach> " +
            "</if>" +
            "<if test='keyword != null and keyword != \"\"'>" +
            "AND tc.name LIKE CONCAT('%', #{keyword}, '%') " +
            "</if>" +
            "ORDER BY tc.created_at DESC, tc.id DESC" +
            "</script>")
    IPage<TestCase> selectUnassociatedCasesPage(Page<TestCase> page,
                                                @Param("planId") String planId,
                                                @Param("projectId") String projectId,
                                                @Param("directoryIds") Collection<String> directoryIds,
                                                @Param("keyword") String keyword);
}
