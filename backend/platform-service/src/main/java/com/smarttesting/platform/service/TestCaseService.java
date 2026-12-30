package com.smarttesting.platform.service;

import cn.hutool.http.HttpRequest;
import cn.hutool.http.HttpResponse;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.smarttesting.platform.entity.CaseCache;
import com.smarttesting.platform.entity.Report;
import com.smarttesting.platform.entity.TestCase;
import com.smarttesting.platform.entity.User;
import com.smarttesting.platform.mapper.CaseCacheMapper;
import com.smarttesting.platform.mapper.ReportMapper;
import com.smarttesting.platform.mapper.TestCaseMapper;
import com.smarttesting.platform.mapper.UserMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.smarttesting.platform.util.CaseVariables;
import com.smarttesting.platform.util.PlaceholderScanner;

import javax.annotation.Resource;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 测试用例服务
 */
@Service
public class TestCaseService extends ServiceImpl<TestCaseMapper, TestCase> {

    @Resource
    private ProjectService projectService;

    /** @Lazy 打破循环依赖：TestCaseService → StepExpander → StepGroupService → TestCaseService */
    @org.springframework.context.annotation.Lazy
    @Resource
    private StepExpander stepExpander;

    @Resource
    private ReportMapper reportMapper;

    @Resource
    private UserMapper userMapper;

    /** 批量补充创建人/更新人展示名（按 created_by / updated_by 查 users；无记录时保持空） */
    public void fillUserNames(List<TestCase> cases) {
        if (cases == null || cases.isEmpty()) return;
        Set<Long> userIds = new LinkedHashSet<>();
        for (TestCase tc : cases) {
            if (tc == null) continue;
            if (tc.getCreatedBy() != null) userIds.add(tc.getCreatedBy());
            if (tc.getUpdatedBy() != null) userIds.add(tc.getUpdatedBy());
        }
        Map<Long, String> names = new HashMap<>();
        if (!userIds.isEmpty()) {
            List<User> users = userMapper.selectBatchIds(userIds);
            if (users != null) {
                for (User user : users) {
                    if (user == null || user.getId() == null) continue;
                    String name = user.getDisplayName();
                    if (name == null || name.isBlank()) name = user.getUsername();
                    names.put(user.getId(), name);
                }
            }
        }
        for (TestCase tc : cases) {
            if (tc == null) continue;
            tc.setCreatedByName(tc.getCreatedBy() == null ? null : names.get(tc.getCreatedBy()));
            tc.setUpdatedByName(tc.getUpdatedBy() == null ? null : names.get(tc.getUpdatedBy()));
        }
    }

    /** 批量补充用例最近报告状态（按 last_report_id 查 reports.status；不改变存储字段） */
    public void fillLastReportStatus(List<TestCase> cases) {
        if (cases == null || cases.isEmpty()) return;
        Set<Long> reportIds = new LinkedHashSet<>();
        for (TestCase tc : cases) {
            if (tc != null && tc.getLastReportId() != null) reportIds.add(tc.getLastReportId());
        }
        Map<Long, String> statusMap = new HashMap<>();
        if (!reportIds.isEmpty()) {
            List<Report> reports = reportMapper.selectBatchIds(reportIds);
            if (reports != null) {
                for (Report report : reports) {
                    if (report != null && report.getId() != null) statusMap.put(report.getId(), report.getStatus());
                }
            }
        }
        for (TestCase tc : cases) {
            if (tc == null) continue;
            tc.setLastReportStatus(tc.getLastReportId() == null ? null : statusMap.get(tc.getLastReportId()));
        }
    }

    /** 补充单个用例最近报告状态 */
    public void fillLastReportStatus(TestCase testCase) {
        if (testCase == null) return;
        fillLastReportStatus(List.of(testCase));
    }

    // ── 变量引用索引（test_cases.variable_refs） ──

    /**
     * 计算用例引用到的变量路径：解析 nlp / yamlFlow / script / url 中的 `${路径}`（跳过 `$${...}` 转义），
     * 去重并保持出现顺序，用 `\n` 拼接。引用只与叶子路径有关、与环境无关。
     *
     * @return 无引用时返回 null
     */
    public static String computeVariableRefs(TestCase testCase) {
        if (testCase == null) return null;
        Set<String> names = new LinkedHashSet<>();
        String[] texts = {testCase.getNlp(), testCase.getYamlFlow(), testCase.getScript(), testCase.getUrl()};
        for (int i = 0; i < texts.length; i++) {
            // 录制脚本：整行注释里的示例占位符（如头部说明里的 ${name}）不算引用
            names.addAll(PlaceholderScanner.names(i == 2 ? PlaceholderScanner.stripLineComments(texts[i]) : texts[i]));
        }
        // 步骤级补充上下文中也可能引用 ${env.x} / ${case.x}
        for (String contextText : com.smarttesting.platform.util.StepContexts.valuesLenient(testCase.getStepContexts())) {
            names.addAll(PlaceholderScanner.names(contextText));
        }
        // 统一步骤列表（steps JSON）的 params 中也可能引用变量
        names.addAll(com.smarttesting.platform.util.Steps.variableNames(testCase.getSteps()));
        return names.isEmpty() ? null : String.join("\n", names);
    }

    /** 保存前重算引用列（所有写入 test_cases 文本的地方都要调用）；含 ref/group 展开后资产内的变量引用 */
    public void refreshVariableRefs(TestCase testCase) {
        if (testCase == null) return;
        Set<String> names = new LinkedHashSet<>();
        String base = computeVariableRefs(testCase);
        if (base != null) {
            for (String n : base.split("\n")) if (!n.isBlank()) names.add(n);
        }
        if (testCase.getSteps() != null && !testCase.getSteps().isBlank()) {
            try {
                String expanded = stepExpander.expandToJson(testCase.getSteps());
                names.addAll(com.smarttesting.platform.util.Steps.variableNames(expanded));
            } catch (RuntimeException ignored) {
                // 展开失败（循环引用/资产缺失）不影响保存，引用列以原始 steps 为准
            }
        }
        testCase.setVariableRefs(names.isEmpty() ? null : String.join("\n", names));
    }

    /**
     * 项目内的变量引用关系：变量路径 → 引用它的用例列表（精确按路径匹配，不做子串匹配）。
     * 只读 variable_refs 一列，避免把用例正文全量搬进内存（3000 条用例仍在毫秒级）。
     */
    public Map<String, List<Map<String, Object>>> variableUsage(String projectId) {
        Map<String, List<Map<String, Object>>> usages = new LinkedHashMap<>();
        if (projectId == null || projectId.isBlank()) return usages;
        List<TestCase> cases = baseMapper.selectList(new QueryWrapper<TestCase>()
                .select("id", "name", "execution_mode", "directory_id", "variable_refs")
                .eq("project_id", projectId)
                .isNotNull("variable_refs")
                .ne("variable_refs", ""));
        for (TestCase tc : cases) {
            String refs = tc.getVariableRefs();
            if (refs == null || refs.isBlank()) continue;
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("caseId", tc.getId());
            item.put("caseName", tc.getName());
            item.put("executionMode", tc.getExecutionMode());
            item.put("directoryId", tc.getDirectoryId());
            for (String path : refs.split("\n")) {
                String key = path.trim();
                if (key.isEmpty()) continue;
                // 环境变量的引用统计只看 env. 前缀与不带前缀的引用；case. 前缀指向用例变量
                CaseVariables.Qualified q = CaseVariables.split(key);
                if (q != null && CaseVariables.CASE_PREFIX.equals(q.getSource())) continue;
                usages.computeIfAbsent(key, k -> new ArrayList<>()).add(item);
            }
        }
        return usages;
    }

    /**
     * 重建项目内所有用例的引用列（存量数据补齐 / 漂移兜底）。
     * 会逐条读取正文重新解析，仅用于运维入口，不在常规查询路径上。
     *
     * @return 实际更新的用例数
     */
    public int rebuildVariableRefs(String projectId) {
        if (projectId == null || projectId.isBlank()) return 0;
        List<TestCase> cases = lambdaQuery().eq(TestCase::getProjectId, projectId).list();
        int updated = 0;
        for (TestCase tc : cases) {
            String next = computeVariableRefs(tc);
            if (java.util.Objects.equals(next, tc.getVariableRefs())) continue;
            tc.setVariableRefs(next);
            updateById(tc);
            updated++;
        }
        return updated;
    }

    /**
     * 按项目ID查询用例（已校验用户对该项目有权限）
     */
    public List<TestCase> listByProjectId(String projectId, Long userId, String role) {
        // 非 sysadmin 需要校验项目权限
        if (userId != null && !"sysadmin".equals(role)) {
            List<String> accessibleIds = projectService.getAccessibleProjectIds(userId, role);
            if (!accessibleIds.contains(projectId)) {
                throw new org.springframework.security.access.AccessDeniedException("无权访问该项目");
            }
        }
        return lambdaQuery()
                .eq(TestCase::getProjectId, projectId)
                .orderByDesc(TestCase::getCreatedAt)
                .list();
    }

    /**
     * 获取所有已授权的用例列表（按用户权限过滤项目）
     */
    public List<TestCase> listWithAuth(Long userId, String role) {
        LambdaQueryWrapper<TestCase> wrapper = new LambdaQueryWrapper<>();
        if (userId != null && !"sysadmin".equals(role)) {
            List<String> projectIds = projectService.getAccessibleProjectIds(userId, role);
            if (projectIds.isEmpty()) {
                return List.of();
            }
            wrapper.in(TestCase::getProjectId, projectIds);
        }
        wrapper.orderByDesc(TestCase::getCreatedAt);
        return list(wrapper);
    }

    /**
     * 批量删除用例
     */
    public int batchDelete(List<String> ids) {
        return baseMapper.deleteBatchIds(ids);
    }

    private static final Logger log = LoggerFactory.getLogger(TestCaseService.class);

    @Resource
    private NlpStandardizationService nlpStandardizationService;

    @Resource
    private ExecuteServiceUrlResolver executeServiceUrlResolver;

    @Resource
    private CaseCacheMapper caseCacheMapper;

    // ── 分片缓存（含占位符用例按 (case_id, cache_key) 保存多份 Midscene 缓存） ──

    public String getShardedCache(String caseId, String cacheKey) {
        CaseCache cache = caseCacheMapper.selectOne(new QueryWrapper<CaseCache>()
                .eq("case_id", caseId).eq("cache_key", cacheKey));
        return cache == null ? null : cache.getContent();
    }

    public List<CaseCache> listShardedCaches(String caseId) {
        return caseCacheMapper.selectList(new QueryWrapper<CaseCache>()
                .eq("case_id", caseId).orderByAsc("cache_key"));
    }

    /** 按 (caseId, cacheKey) 覆盖写入（存在则更新） */
    public void upsertShardedCache(String caseId, String cacheKey, String content) {
        CaseCache existing = caseCacheMapper.selectOne(new QueryWrapper<CaseCache>()
                .eq("case_id", caseId).eq("cache_key", cacheKey));
        if (existing == null) {
            CaseCache cache = new CaseCache();
            cache.setCaseId(caseId);
            cache.setCacheKey(cacheKey);
            cache.setContent(content);
            caseCacheMapper.insert(cache);
        } else {
            existing.setContent(content);
            caseCacheMapper.updateById(existing);
        }
    }

    public void deleteShardedCaches(String caseId) {
        caseCacheMapper.delete(new QueryWrapper<CaseCache>().eq("case_id", caseId));
    }

    /** 删除单个分片缓存（cacheKey = env_{环境ID} / base） */
    public void deleteShardedCache(String caseId, String cacheKey) {
        caseCacheMapper.delete(new QueryWrapper<CaseCache>()
                .eq("case_id", caseId).eq("cache_key", cacheKey));
    }

    /** 清除用例单一缓存（test_cases.cache_content）：updateById 忽略 null，需显式置空 */
    public void clearSingleCache(String caseId) {
        baseMapper.update(null, new UpdateWrapper<TestCase>().eq("id", caseId).set("cache_content", null));
    }

    /** 删除全部缓存：单一缓存 + 所有环境分片 */
    public void clearAllCaches(String caseId) {
        clearSingleCache(caseId);
        deleteShardedCaches(caseId);
    }

    /** 清除用例的执行环境：updateById 忽略 null 字段，清除必须显式置空才能落库 */
    /**
     * 保存时校验并写入用例变量（openspec/changes/case-variables design D1）。
     * 不传 = 不修改；{@code {}} = 清空。来源表与变量树对齐后一并保存。
     *
     * @throws IllegalArgumentException 变量 JSON 非法 / 超限 / 顶层使用保留名 case、env
     */
    public void applyCaseVariables(TestCase target, String caseVariables, String caseVariableSources) {
        if (target == null || caseVariables == null) return;
        String normalized = CaseVariables.normalize(caseVariables);
        if (normalized == null) {
            target.setCaseVariables(null);
            target.setCaseVariableSources(null);
            return;
        }
        target.setCaseVariables(normalized);
        target.setCaseVariableSources(CaseVariables.alignSources(caseVariableSources,
                CaseVariables.variablesOf(normalized)));
    }

    public void clearEnvironment(String caseId) {
        baseMapper.update(null, new UpdateWrapper<TestCase>().eq("id", caseId).set("environment_id", null));
    }

    /**
     * 批量标准化项目下用例的 NLP 步骤说明（存量用例治理）。
     * 单条失败不阻塞整体；AI 不可用时由标准化服务自动降级本地关键词标记。
     */
    public Map<String, Object> standardizeBatch(String projectId, Long userId, String role) {
        List<TestCase> cases = listByProjectId(projectId, userId, role);
        int total = 0, changed = 0, failed = 0;
        for (TestCase tc : cases) {
            String nlp = tc.getNlp();
            if (nlp == null || nlp.isBlank()) continue;
            total++;
            try {
                com.smarttesting.platform.service.NlpStandardizationService.StandardizeResult standardized =
                        nlpStandardizationService.standardizeWithContexts(nlp, tc.getStepContexts());
                String nextNlp = standardized == null ? null : standardized.getNlp();
                String nextContexts = standardized == null ? null : standardized.getStepContexts();
                boolean nlpChanged = nextNlp != null && !nextNlp.isBlank() && !nextNlp.equals(nlp);
                boolean contextsChanged = nextContexts != null && !nextContexts.equals(
                        tc.getStepContexts() == null || tc.getStepContexts().isBlank() ? "{}" : tc.getStepContexts());
                if (nlpChanged || contextsChanged) {
                    if (nlpChanged) {
                        tc.setNlp(nextNlp);
                        // NLP 变更同步失效录制脚本（与单条编辑的 STALE 语义一致）
                        if (tc.getScript() != null && !tc.getScript().isBlank()
                                && "RECORDED".equalsIgnoreCase(tc.getScriptStatus())) {
                            tc.setScriptStatus("STALE");
                            log.info("[TestCase] 批量标准化变更 NLP，录制脚本置为 STALE: caseId={}", tc.getId());
                        }
                    }
                    if (nextContexts != null && !nextContexts.equals(tc.getStepContexts())) {
                        tc.setStepContexts(nextContexts);
                    }
                    refreshVariableRefs(tc);
                    updateById(tc);
                    changed++;
                }
            } catch (Exception e) {
                failed++;
                log.warn("[TestCase] 批量标准化单条失败: caseId={}, {}", tc.getId(), e.getMessage());
            }
        }
        log.info("[TestCase] 批量标准化完成: projectId={}, total={}, changed={}, failed={}", projectId, total, changed, failed);
        Map<String, Object> result = new HashMap<>();
        result.put("total", total);
        result.put("changed", changed);
        result.put("failed", failed);
        return result;
    }

    /**
     * 存量 NLP 机械迁移为统一步骤列表：每非空行 → opType=aiAct、intent=原行文本的 act 步（缓存键不变、近乎无损）。
     * 仅迁移尚无 steps 的用例；已有 steps 的跳过。不改 nlp（保留派生来源），动态标签行 cacheable=false。
     */
    public Map<String, Object> migrateNlpToStepsBatch(String projectId, Long userId, String role) {
        List<TestCase> cases = listByProjectId(projectId, userId, role);
        int total = 0, migrated = 0, skipped = 0, failed = 0;
        for (TestCase tc : cases) {
            String nlp = tc.getNlp();
            if (nlp == null || nlp.isBlank()) continue;
            total++;
            if (com.smarttesting.platform.util.Steps.hasSteps(tc.getSteps())) { skipped++; continue; }
            try {
                List<java.util.Map<String, Object>> steps = com.smarttesting.platform.util.Steps.migrateFromNlp(nlp);
                if (steps.isEmpty()) { skipped++; continue; }
                tc.setSteps(com.smarttesting.platform.util.Steps.toJson(steps));
                refreshVariableRefs(tc);
                updateById(tc);
                migrated++;
            } catch (Exception e) {
                failed++;
                log.warn("[TestCase] 存量迁移单条失败: caseId={}, {}", tc.getId(), e.getMessage());
            }
        }
        log.info("[TestCase] 存量 NLP→steps 迁移完成: projectId={}, total={}, migrated={}, skipped={}, failed={}",
                projectId, total, migrated, skipped, failed);
        Map<String, Object> result = new HashMap<>();
        result.put("total", total);
        result.put("migrated", migrated);
        result.put("skipped", skipped);
        result.put("failed", failed);
        return result;
    }

    /**
     * 获取用例缓存：DB 优先；DB 为空时回源执行引擎磁盘缓存（真相源）并回填 DB，
     * 保证用例管理看到的是最新缓存。
     */
    public String getCacheWithFallback(String id, Long userId) {
        TestCase testCase = getById(id);
        if (testCase == null) return null;
        if (testCase.getCacheContent() != null && !testCase.getCacheContent().isBlank()) {
            return testCase.getCacheContent();
        }
        try {
            String baseUrl = executeServiceUrlResolver.resolve(userId, testCase.getProjectId());
            HttpResponse resp = HttpRequest.get(baseUrl + "/cache/" + id).timeout(10000).execute();
            if (resp.isOk()) {
                String content = resp.body();
                if (content != null && !content.isBlank()) {
                    testCase.setCacheContent(content);
                    updateById(testCase);
                    log.info("[TestCase] 缓存已从执行引擎回源并回填: caseId={}", id);
                    return content;
                }
            }
        } catch (Exception e) {
            log.warn("[TestCase] 缓存回源执行引擎失败: caseId={}, {}", id, e.getMessage());
        }
        return null;
    }
}
