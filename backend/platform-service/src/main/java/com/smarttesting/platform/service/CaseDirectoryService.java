package com.smarttesting.platform.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.smarttesting.platform.entity.CaseDirectory;
import com.smarttesting.platform.entity.TestCase;
import com.smarttesting.platform.mapper.CaseDirectoryMapper;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class CaseDirectoryService extends ServiceImpl<CaseDirectoryMapper, CaseDirectory> {
    @Resource private TestCaseService testCaseService;

    public List<CaseDirectory> listByProject(String projectId) {
        return lambdaQuery().eq(CaseDirectory::getProjectId, projectId)
                .orderByAsc(CaseDirectory::getCreatedAt).list();
    }

    /**
     * 解析选中目录及其全部子孙目录 ID（只基于传入的目录集合，不查库）
     */
    public static Set<String> collectDescendantIds(List<CaseDirectory> all, String rootId) {
        Set<String> result = new LinkedHashSet<>();
        if (rootId == null || rootId.isBlank() || all == null) return result;
        Map<String, List<String>> children = new HashMap<>();
        for (CaseDirectory dir : all) {
            if (dir == null || dir.getId() == null) continue;
            if (dir.getParentId() != null && !dir.getParentId().isBlank()) {
                children.computeIfAbsent(dir.getParentId(), k -> new ArrayList<>()).add(dir.getId());
            }
        }
        Deque<String> queue = new ArrayDeque<>();
        queue.add(rootId);
        while (!queue.isEmpty()) {
            String id = queue.poll();
            if (!result.add(id)) continue;
            for (String child : children.getOrDefault(id, List.of())) {
                queue.add(child);
            }
        }
        return result;
    }

    /**
     * 目录筛选条件：directoryId 为空返回空列表（表示不按目录过滤），否则返回该目录及其全部子孙目录 ID
     */
    public List<String> resolveDirectoryFilterIds(String projectId, String directoryId) {
        if (directoryId == null || directoryId.isBlank() || projectId == null || projectId.isBlank()) {
            return List.of();
        }
        return new ArrayList<>(collectDescendantIds(listByProject(projectId), directoryId));
    }

    public void deleteDirectory(String id) {
        CaseDirectory directory = getById(id);
        if (directory == null) throw new IllegalArgumentException("目录不存在");
        long childCount = lambdaQuery().eq(CaseDirectory::getParentId, id).count();
        if (childCount > 0) throw new IllegalArgumentException("该目录含有子目录，无法删除");
        long caseCount = testCaseService.lambdaQuery().eq(TestCase::getDirectoryId, id).count();
        if (caseCount > 0) throw new IllegalArgumentException("该目录下存在测试用例，无法删除");
        removeById(id);
    }
}
