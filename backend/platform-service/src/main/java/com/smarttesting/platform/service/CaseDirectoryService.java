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

    /**
     * 校验目录移动目标：不能移动到自身、不能移动到自己的子孙目录下、父目录必须属于同一项目
     */
    public static void validateMove(String id, String projectId, String newParentId,
                                    CaseDirectory parent, List<CaseDirectory> all) {
        if (newParentId == null || newParentId.isBlank()) return;
        if (newParentId.equals(id)) throw new IllegalArgumentException("不能将目录移动到自身下");
        if (parent == null || projectId == null || !projectId.equals(parent.getProjectId())) {
            throw new IllegalArgumentException("父目录不存在或不属于同一项目");
        }
        if (collectDescendantIds(all, id).contains(newParentId)) {
            throw new IllegalArgumentException("不能将目录移动到其子目录下");
        }
    }

    /**
     * 更新目录：重命名 / 移动父目录（parentId 为空表示移动到根目录）
     */
    public CaseDirectory updateDirectory(String id, String name, String parentId) {
        CaseDirectory directory = getById(id);
        if (directory == null) throw new IllegalArgumentException("目录不存在");
        String trimmedName = name == null ? "" : name.trim();
        if (trimmedName.isEmpty()) throw new IllegalArgumentException("目录名称不能为空");
        if (trimmedName.length() > 100) throw new IllegalArgumentException("目录名称不能超过100个字符");
        String normalizedParent = (parentId == null || parentId.isBlank()) ? null : parentId.trim();
        CaseDirectory parent = normalizedParent == null ? null : getById(normalizedParent);
        validateMove(id, directory.getProjectId(), normalizedParent, parent, listByProject(directory.getProjectId()));
        // updateById 会忽略 null 字段，清空 parentId（移到根目录）必须用显式 set
        lambdaUpdate()
                .eq(CaseDirectory::getId, id)
                .set(CaseDirectory::getName, trimmedName)
                .set(CaseDirectory::getParentId, normalizedParent)
                .update();
        return getById(id);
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
