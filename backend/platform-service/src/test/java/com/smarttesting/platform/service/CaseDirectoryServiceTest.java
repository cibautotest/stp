package com.smarttesting.platform.service;

import com.smarttesting.platform.entity.CaseDirectory;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 目录子孙解析（计划关联用例按目录筛选时含子目录）
 */
class CaseDirectoryServiceTest {

    private CaseDirectory dir(String id, String parentId) {
        CaseDirectory directory = new CaseDirectory();
        directory.setId(id);
        directory.setParentId(parentId);
        return directory;
    }

    @Test
    void collectDescendantIds_includesSelfAndAllDescendants() {
        List<CaseDirectory> all = List.of(
                dir("root", null),
                dir("child", "root"),
                dir("grandchild", "child"),
                dir("other", null),
                dir("otherChild", "other")
        );

        Set<String> result = CaseDirectoryService.collectDescendantIds(all, "root");

        assertEquals(List.of("root", "child", "grandchild"), List.copyOf(result));
    }

    @Test
    void collectDescendantIds_nullOrBlankRootReturnsEmpty() {
        List<CaseDirectory> all = List.of(dir("root", null));
        assertTrue(CaseDirectoryService.collectDescendantIds(all, null).isEmpty());
        assertTrue(CaseDirectoryService.collectDescendantIds(all, "  ").isEmpty());
        assertTrue(CaseDirectoryService.collectDescendantIds(null, "root").isEmpty());
    }

    @Test
    void collectDescendantIds_handlesCycleWithoutInfiniteLoop() {
        List<CaseDirectory> all = List.of(
                dir("a", "b"),
                dir("b", "a")
        );
        Set<String> result = CaseDirectoryService.collectDescendantIds(all, "a");
        assertEquals(Set.of("a", "b"), result);
    }

    @Test
    void collectDescendantIds_unknownRootStillReturnsRoot() {
        List<CaseDirectory> all = List.of(dir("root", null));
        assertEquals(Set.of("missing"), CaseDirectoryService.collectDescendantIds(all, "missing"));
    }
}
