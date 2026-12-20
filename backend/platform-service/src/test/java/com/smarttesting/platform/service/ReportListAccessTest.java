package com.smarttesting.platform.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.smarttesting.platform.entity.Report;
import com.smarttesting.platform.entity.TestCase;
import com.smarttesting.platform.mapper.ReportMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 报告列表的权限过滤：普通用户按"有权限的用例"过滤，同时必须能看到其有权限项目下的批次报告（批次报告不属于任何用例） */
@ExtendWith(MockitoExtension.class)
class ReportListAccessTest {

    @Mock private ReportMapper reportMapper;
    @Mock private ProjectService projectService;
    @InjectMocks private ReportService reportService;

    @BeforeAll
    static void initTableInfo() {
        // Lambda 条件需要实体列名缓存
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), Report.class);
    }

    /** 用例服务：lambdaQuery 链式调用返回自身，list() 返回给定用例 */
    @SuppressWarnings("unchecked")
    private void casesOfProject(TestCase... cases) {
        com.baomidou.mybatisplus.extension.conditions.query.LambdaQueryChainWrapper<TestCase> chain =
                mock(com.baomidou.mybatisplus.extension.conditions.query.LambdaQueryChainWrapper.class, RETURNS_SELF);
        when(chain.list()).thenReturn(List.of(cases));
        TestCaseService testCaseService = mock(TestCaseService.class);
        when(testCaseService.lambdaQuery()).thenReturn(chain);
        ReflectionTestUtils.setField(reportService, "testCaseService", testCaseService);
    }

    @SuppressWarnings("unchecked")
    private String capturedSql() {
        ArgumentCaptor<Wrapper<Report>> captor = ArgumentCaptor.forClass(Wrapper.class);
        verify(reportMapper).selectPage(any(), captor.capture());
        return captor.getValue().getSqlSegment();
    }

    @Test
    @DisplayName("普通用户：有权限的用例报告 + 有权限项目下的批次报告")
    void generalUserSeesBatchReportsOfAccessibleProjects() {
        when(projectService.getAccessibleProjectIds(7L, "general")).thenReturn(List.of("p1"));
        when(reportMapper.selectPage(any(), any())).thenReturn(new Page<>(1, 10));
        casesOfProject(new TestCase());

        reportService.pageReports(1, 10, 7L, "general", null, null);

        assertThat(capturedSql()).contains("case_id").contains("type").contains("project_id");
    }

    @Test
    @DisplayName("普通用户：项目下没有用例时仍然查询批次报告，而不是直接返回空页")
    void generalUserWithoutCasesStillQueriesBatchReports() {
        when(projectService.getAccessibleProjectIds(7L, "general")).thenReturn(List.of("p1"));
        when(reportMapper.selectPage(any(), any())).thenReturn(new Page<>(1, 10));
        casesOfProject();

        IPage<Report> page = reportService.pageReports(1, 10, 7L, "general", null, null);

        assertThat(page).isNotNull();
        assertThat(capturedSql()).contains("type").contains("project_id").doesNotContain("case_id");
    }

    @Test
    @DisplayName("系统管理员：不加权限过滤")
    void sysadminHasNoAccessFilter() {
        when(reportMapper.selectPage(any(), any())).thenReturn(new Page<>(1, 10));

        reportService.pageReports(1, 10, 1L, "sysadmin", null, null);

        verify(projectService, never()).getAccessibleProjectIds(any(), any());
        // 权限过滤只影响 case_id/project_id 条件；固定的计划报告/历史批次排除条件仍保留
        assertThat(capturedSql()).doesNotContain("case_id").doesNotContain("project_id");
    }
}
