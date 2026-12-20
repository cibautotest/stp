package com.smarttesting.platform.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.smarttesting.platform.entity.ApiExchange;
import com.smarttesting.platform.entity.Environment;
import com.smarttesting.platform.entity.ExecutionRecord;
import com.smarttesting.platform.entity.Report;
import com.smarttesting.platform.entity.RootCauseAnalysis;
import com.smarttesting.platform.entity.TestCase;
import com.smarttesting.platform.entity.User;
import com.smarttesting.platform.entity.UserProject;
import com.smarttesting.platform.mapper.ApiExchangeMapper;
import com.smarttesting.platform.mapper.EnvironmentMapper;
import com.smarttesting.platform.mapper.ExecutionRecordMapper;
import com.smarttesting.platform.mapper.ReportMapper;
import com.smarttesting.platform.mapper.RootCauseAnalysisMapper;
import com.smarttesting.platform.mapper.UserMapper;
import com.smarttesting.platform.mapper.UserProjectMapper;
import com.smarttesting.platform.util.ReportConstants;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 报告服务
 */
@Service
public class ReportService extends ServiceImpl<ReportMapper, Report> {

    @Value("${reports.storage-directory:./data/reports}")
    private String storageDirectory;

    @Resource
    private TestCaseService testCaseService;

    @Resource
    private ProjectService projectService;

    @Resource
    private ExecutionRecordMapper executionRecordMapper;

    @Resource
    private ReportStepService reportStepService;

    @Resource
    private EnvironmentMapper environmentMapper;

    @Resource
    private UserMapper userMapper;

    @Resource
    private UserProjectMapper userProjectMapper;

    @Resource
    private RootCauseAnalysisMapper rootCauseAnalysisMapper;

    @Resource
    private ApiExchangeMapper apiExchangeMapper;

    public boolean canAccessReport(Report report, Long userId, String role) {
        if (report == null) return false;
        if ("sysadmin".equals(role)) return true;
        if (userId == null || report.getProjectId() == null) return false;
        List<String> ids = projectService.getAccessibleProjectIds(userId, role);
        return ids != null && ids.contains(report.getProjectId());
    }

    public boolean canAccessProject(String projectId, Long userId, String role) {
        if ("sysadmin".equals(role)) return true;
        if (projectId == null || userId == null) return false;
        List<String> ids = projectService.getAccessibleProjectIds(userId, role);
        return ids != null && ids.contains(projectId);
    }

    /**
     * 根据用例ID获取报告
     */
    public Report getByCaseId(String caseId) {
        return lambdaQuery()
                .eq(Report::getCaseId, caseId)
                .orderByDesc(Report::getCreatedAt)
                .last("LIMIT 1")
                .one();
    }

    /**
     * 分页查询用例报告（兼容旧签名）
     */
    public IPage<Report> pageReports(int pageNum, int pageSize, Long userId, String role, String projectId, String directoryId) {
        return pageReports(pageNum, pageSize, userId, role, projectId, directoryId, null, null, null, null);
    }

    /**
     * 分页查询用例报告：排除计划内用例报告与历史 LEGACY_BATCH，支持环境/执行人/方式/状态筛选
     */
    public IPage<Report> pageReports(int pageNum, int pageSize, Long userId, String role, String projectId,
                                     String directoryId, String environmentId, Long executorId,
                                     String triggerType, String status) {
        IPage<Report> page = queryReports(pageNum, pageSize, userId, role, projectId, directoryId,
                environmentId, executorId, triggerType, status);
        attachDisplayFields(page.getRecords());
        return page;
    }

    /** 计划报告详情里的用例报告列表 */
    public IPage<Report> pagePlanCaseReports(Long planReportId, int pageNum, int pageSize) {
        LambdaQueryWrapper<Report> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(Report::getPlanReportId, planReportId).orderByAsc(Report::getId);
        IPage<Report> page = page(new Page<>(pageNum, pageSize), wrapper);
        attachDisplayFields(page.getRecords());
        return page;
    }

    /**
     * 为报告补充执行环境名称与执行人名称；历史报告 environment_id 为空时回退按 execution_id 查执行记录。
     */
    public void attachDisplayFields(List<Report> reports) {
        if (reports == null || reports.isEmpty()) return;

        Map<String, String> fallbackEnvByExecution = new HashMap<>();
        List<String> missingEnvExecutionIds = reports.stream()
                .filter(r -> (r.getEnvironmentId() == null || r.getEnvironmentId().isBlank())
                        && r.getExecutionId() != null && !r.getExecutionId().isBlank())
                .map(Report::getExecutionId)
                .distinct()
                .collect(Collectors.toList());
        if (!missingEnvExecutionIds.isEmpty()) {
            List<ExecutionRecord> records = executionRecordMapper.selectList(new QueryWrapper<ExecutionRecord>()
                    .select("execution_id", "environment_id").in("execution_id", missingEnvExecutionIds));
            for (ExecutionRecord r : records) {
                if (r.getExecutionId() != null && r.getEnvironmentId() != null) {
                    fallbackEnvByExecution.put(r.getExecutionId(), r.getEnvironmentId());
                }
            }
        }

        Set<String> envIds = new LinkedHashSet<>();
        for (Report report : reports) {
            String envId = report.getEnvironmentId();
            if ((envId == null || envId.isBlank()) && report.getExecutionId() != null) {
                envId = fallbackEnvByExecution.get(report.getExecutionId());
            }
            if (envId != null && !envId.isBlank()) envIds.add(envId);
        }
        Map<String, String> envNames = new HashMap<>();
        if (!envIds.isEmpty()) {
            for (Environment env : environmentMapper.selectList(new QueryWrapper<Environment>()
                    .select("id", "name").in("id", new ArrayList<>(envIds)))) {
                envNames.put(env.getId(), env.getName());
            }
        }

        Set<Long> userIds = reports.stream().map(Report::getUserId)
                .filter(id -> id != null).collect(Collectors.toSet());
        Map<Long, String> userNames = new HashMap<>();
        if (!userIds.isEmpty()) {
            for (User user : userMapper.selectBatchIds(userIds)) {
                userNames.put(user.getId(), displayName(user));
            }
        }

        for (Report report : reports) {
            String envId = report.getEnvironmentId();
            if ((envId == null || envId.isBlank()) && report.getExecutionId() != null) {
                envId = fallbackEnvByExecution.get(report.getExecutionId());
            }
            report.setEnvironmentId(envId);
            report.setEnvironmentName(envId == null ? null : envNames.get(envId));
            report.setUserName(report.getUserId() == null ? null : userNames.get(report.getUserId()));
        }
    }

    /** 兼容旧调用名 */
    public void attachEnvironmentNames(List<Report> reports) {
        attachDisplayFields(reports);
    }

    /**
     * 报告详情富化：补充环境/执行人名称、关联用例名称；历史报告未保存执行配置快照时
     * 回退取关联用例当前执行配置并标记 executionConfigLegacy。
     */
    public Report enrichDetail(Report report) {
        if (report == null) return null;
        attachDisplayFields(List.of(report));
        if (report.getCaseId() != null && !report.getCaseId().isBlank()) {
            TestCase testCase = testCaseService.getById(report.getCaseId());
            if (testCase != null) {
                report.setCaseName(testCase.getName());
                if ((report.getExecutionConfig() == null || report.getExecutionConfig().isBlank())
                        && testCase.getExecutionConfig() != null && !testCase.getExecutionConfig().isBlank()) {
                    report.setExecutionConfig(testCase.getExecutionConfig());
                    report.setExecutionConfigLegacy(true);
                }
            }
        }
        return report;
    }

    private IPage<Report> queryReports(int pageNum, int pageSize, Long userId, String role, String projectId,
                                       String directoryId, String environmentId, Long executorId,
                                       String triggerType, String status) {
        LambdaQueryWrapper<Report> wrapper = new LambdaQueryWrapper<>();

        // 非 sysadmin 只返回有权限项目的报告
        if (userId != null && !"sysadmin".equals(role)) {
            List<String> projectIds = projectService.getAccessibleProjectIds(userId, role);
            if (projectIds == null || projectIds.isEmpty()) {
                return new Page<>(pageNum, pageSize);
            }
            List<String> caseIds = testCaseService.lambdaQuery()
                    .in(TestCase::getProjectId, projectIds)
                    .list()
                    .stream()
                    .map(TestCase::getId)
                    .collect(Collectors.toList());
            if (caseIds.isEmpty()) {
                wrapper.eq(Report::getType, ReportConstants.TYPE_BATCH).in(Report::getProjectId, projectIds);
            } else {
                wrapper.and(w -> w.in(Report::getCaseId, caseIds)
                        .or(b -> b.eq(Report::getType, ReportConstants.TYPE_BATCH).in(Report::getProjectId, projectIds)));
            }
        }

        // 排除计划内用例报告（只在计划报告详情展示）与历史混合 BATCH 报告
        wrapper.isNull(Report::getPlanReportId);
        wrapper.ne(Report::getType, ReportConstants.TYPE_LEGACY_BATCH);

        if (projectId != null && !projectId.isBlank()) wrapper.eq(Report::getProjectId, projectId);
        if (directoryId != null && !directoryId.isBlank()) wrapper.eq(Report::getDirectoryId, directoryId);
        if (environmentId != null && !environmentId.isBlank()) wrapper.eq(Report::getEnvironmentId, environmentId);
        if (executorId != null) wrapper.eq(Report::getUserId, executorId);
        if (triggerType != null && !triggerType.isBlank()) wrapper.eq(Report::getTriggerType, triggerType);
        if (status != null && !status.isBlank()) wrapper.eq(Report::getStatus, status);
        wrapper.orderByDesc(Report::getCreatedAt);
        return page(new Page<>(pageNum, pageSize), wrapper);
    }

    /**
     * 筛选项：执行人列表（项目可访问成员）与环境列表（项目环境）
     */
    public Map<String, Object> filterOptions(String projectId, Long userId, String role) {
        List<String> projectIds;
        if (projectId != null && !projectId.isBlank()) {
            if (!canAccessProject(projectId, userId, role)) {
                return Map.of("users", List.of(), "environments", List.of());
            }
            projectIds = List.of(projectId);
        } else if ("sysadmin".equals(role)) {
            projectIds = projectService.lambdaQuery()
                    .select(com.smarttesting.platform.entity.Project::getId)
                    .eq(com.smarttesting.platform.entity.Project::getDeleted, 0)
                    .list().stream().map(com.smarttesting.platform.entity.Project::getId).collect(Collectors.toList());
        } else {
            projectIds = userId == null ? List.of() : projectService.getAccessibleProjectIds(userId, role);
        }
        if (projectIds == null || projectIds.isEmpty()) {
            return Map.of("users", List.of(), "environments", List.of());
        }

        List<UserProject> links = userProjectMapper.selectList(new QueryWrapper<UserProject>().in("project_id", projectIds));
        Set<Long> userIds = links.stream().map(UserProject::getUserId).filter(id -> id != null)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        if (userIds.isEmpty() && userId != null) userIds.add(userId);
        List<Map<String, Object>> users = new ArrayList<>();
        if (!userIds.isEmpty()) {
            List<User> userList = userMapper.selectBatchIds(userIds);
            userList.stream()
                    .filter(u -> u.getDeleted() == null || u.getDeleted() == 0)
                    .sorted((a, b) -> String.valueOf(displayName(a)).compareTo(String.valueOf(displayName(b))))
                    .forEach(u -> {
                        Map<String, Object> item = new HashMap<>();
                        item.put("id", u.getId());
                        item.put("name", displayName(u));
                        users.add(item);
                    });
        }

        List<Environment> environments = environmentMapper.selectList(new QueryWrapper<Environment>()
                .in("project_id", projectIds).orderByAsc("created_at"));
        List<Map<String, Object>> envs = new ArrayList<>();
        for (Environment env : environments) {
            Map<String, Object> item = new HashMap<>();
            item.put("id", env.getId());
            item.put("name", env.getName());
            envs.add(item);
        }
        Map<String, Object> result = new HashMap<>();
        result.put("users", users);
        result.put("environments", envs);
        return result;
    }

    /** 报告改名（权限与校验由 Controller 负责） */
    public Report renameReport(Long id, String name) {
        Report existing = getById(id);
        if (existing == null) return null;
        Report patch = new Report();
        patch.setId(id);
        patch.setName(name.trim());
        updateById(patch);
        return getById(id);
    }

    /**
     * 删除报告（单条）：删除数据库记录、归档 HTML、关联接口记录与根因分析
     */
    public boolean deleteReport(Long id) {
        Report report = getById(id);
        if (report == null) return false;
        boolean deleted = removeById(id);
        if (deleted) {
            deleteArchivedFile(extractExecutionIdFromResult(report.getResult()));
            rootCauseAnalysisMapper.delete(new QueryWrapper<RootCauseAnalysis>().eq("report_id", id));
            apiExchangeMapper.delete(new QueryWrapper<ApiExchange>().eq("report_id", id));
            reportStepService.deleteByReport(id);
        }
        return deleted;
    }

    private String extractExecutionIdFromResult(String result) {
        if (result == null) return null;
        String prefix = "/api/platform/reports/content/";
        if (result.startsWith(prefix)) {
            String executionId = result.substring(prefix.length());
            if (executionId.matches("[A-Za-z0-9_-]{1,128}")) return executionId;
        }
        return null;
    }

    private void deleteArchivedFile(String executionId) {
        if (executionId == null) return;
        try {
            Path dir = Path.of(storageDirectory).toAbsolutePath().normalize();
            Path file = dir.resolve(executionId + ".html").normalize();
            if (file.startsWith(dir)) Files.deleteIfExists(file);
        } catch (Exception ignored) {
            // Database deletion is authoritative; an orphan can be safely cleaned later.
        }
    }

    private static String displayName(User user) {
        if (user == null) return null;
        if (user.getDisplayName() != null && !user.getDisplayName().isBlank()) return user.getDisplayName();
        return user.getUsername();
    }
}
