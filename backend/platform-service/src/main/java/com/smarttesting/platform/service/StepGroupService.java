package com.smarttesting.platform.service;

import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smarttesting.platform.entity.StepGroup;
import com.smarttesting.platform.entity.StepGroupVersion;
import com.smarttesting.platform.entity.TestCase;
import com.smarttesting.platform.mapper.StepGroupMapper;
import com.smarttesting.platform.mapper.StepGroupVersionMapper;
import com.smarttesting.platform.util.Steps;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 步骤组资产服务（照 login_methods 模式）：CRUD、保存自动版本快照、回滚、影响面、被引用禁删、入参签名校验、跨项目 fork。
 */
@Service
public class StepGroupService extends ServiceImpl<StepGroupMapper, StepGroup> {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final TypeReference<List<Map<String, Object>>> LIST_TYPE =
            new TypeReference<List<Map<String, Object>>>() { };

    @Resource private StepGroupVersionMapper versionMapper;
    @Resource private TestCaseService testCaseService;

    public List<StepGroup> listByProject(String projectId) {
        return lambdaQuery().eq(StepGroup::getProjectId, projectId)
                .orderByAsc(StepGroup::getCreatedAt).list();
    }

    public void createGroup(StepGroup group, Long userId) {
        if (group.getProjectId() == null || group.getProjectId().isBlank()) {
            throw new IllegalArgumentException("projectId is required");
        }
        if (group.getName() == null || group.getName().isBlank()) {
            throw new IllegalArgumentException("name is required");
        }
        group.setVersion(1);
        group.setCreatedBy(userId);
        group.setUpdatedBy(userId);
        group.setCreatedAt(LocalDateTime.now());
        group.setUpdatedAt(LocalDateTime.now());
        save(group);
        snapshot(group, userId);
    }

    public void updateGroup(StepGroup group, Long userId) {
        StepGroup existing = getById(group.getId());
        if (existing == null) throw new IllegalArgumentException("步骤组资产不存在");
        if (group.getProjectId() == null || group.getProjectId().isBlank()) {
            group.setProjectId(existing.getProjectId());
        }
        // 入参签名变更：校验所有引用方实参绑定仍满足新签名（必填且无默认值的入参必须被绑定）
        String newParams = group.getParams() != null ? group.getParams() : existing.getParams();
        validateSignature(existing.getProjectId(), group.getId(), newParams);
        int nextVersion = (existing.getVersion() == null ? 1 : existing.getVersion()) + 1;
        group.setVersion(nextVersion);
        group.setUpdatedBy(userId);
        group.setUpdatedAt(LocalDateTime.now());
        updateById(group);
        StepGroup saved = getById(group.getId());
        snapshot(saved, userId);
    }

    /** 回滚 = 以指定版本快照内容生成一个新版本（前进式，不改历史）。 */
    public void rollback(String groupId, int version, Long userId) {
        StepGroup existing = getById(groupId);
        if (existing == null) throw new IllegalArgumentException("步骤组资产不存在");
        StepGroupVersion snap = versionMapper.selectOne(
                new com.baomidou.mybatisplus.core.conditions.query.QueryWrapper<StepGroupVersion>()
                        .eq("group_id", groupId).eq("version", version));
        if (snap == null) throw new IllegalArgumentException("版本不存在: v" + version);
        StepGroup update = new StepGroup();
        update.setId(groupId);
        update.setName(snap.getName());
        update.setDescription(snap.getDescription());
        update.setSteps(snap.getSteps());
        update.setParams(snap.getParams());
        update.setOutputs(snap.getOutputs());
        update.setVersion((existing.getVersion() == null ? 1 : existing.getVersion()) + 1);
        update.setUpdatedBy(userId);
        update.setUpdatedAt(LocalDateTime.now());
        updateById(update);
        snapshot(getById(groupId), userId);
    }

    public List<StepGroupVersion> versions(String groupId) {
        return versionMapper.selectList(
                new com.baomidou.mybatisplus.core.conditions.query.QueryWrapper<StepGroupVersion>()
                        .eq("group_id", groupId).orderByDesc("version"));
    }

    /** 引用影响面：本项目内 steps 引用了该资产的用例清单。 */
    public List<Map<String, Object>> impact(String groupId) {
        StepGroup group = getById(groupId);
        if (group == null) throw new IllegalArgumentException("步骤组资产不存在");
        List<Map<String, Object>> result = new ArrayList<>();
        List<TestCase> cases = testCaseService.lambdaQuery()
                .eq(TestCase::getProjectId, group.getProjectId())
                .isNotNull(TestCase::getSteps).list();
        for (TestCase tc : cases) {
            if (Steps.referencedAssetIds(tc.getSteps()).contains(groupId)) {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("caseId", tc.getId());
                item.put("caseName", tc.getName());
                result.add(item);
            }
        }
        return result;
    }

    public void deleteGroup(String groupId) {
        StepGroup group = getById(groupId);
        if (group == null) throw new IllegalArgumentException("步骤组资产不存在");
        if (!impact(groupId).isEmpty()) {
            throw new IllegalArgumentException("该步骤组资产已被测试用例引用，无法删除");
        }
        removeById(groupId);
    }

    /** 跨项目 fork：拷贝资产到目标项目（纯拷贝，无引用关系）。 */
    public StepGroup fork(String groupId, String targetProjectId, Long userId) {
        StepGroup src = getById(groupId);
        if (src == null) throw new IllegalArgumentException("步骤组资产不存在");
        if (targetProjectId == null || targetProjectId.isBlank()) {
            throw new IllegalArgumentException("targetProjectId is required");
        }
        StepGroup copy = new StepGroup();
        copy.setProjectId(targetProjectId);
        copy.setName(src.getName());
        copy.setDescription(src.getDescription());
        copy.setSteps(src.getSteps());
        copy.setParams(src.getParams());
        copy.setOutputs(src.getOutputs());
        createGroup(copy, userId);
        return copy;
    }

    private void snapshot(StepGroup group, Long userId) {
        StepGroupVersion snap = new StepGroupVersion();
        snap.setGroupId(group.getId());
        snap.setVersion(group.getVersion());
        snap.setName(group.getName());
        snap.setDescription(group.getDescription());
        snap.setSteps(group.getSteps());
        snap.setParams(group.getParams());
        snap.setOutputs(group.getOutputs());
        snap.setCreatedBy(userId);
        snap.setCreatedAt(LocalDateTime.now());
        versionMapper.insert(snap);
    }

    /**
     * 入参签名校验：新签名中「必填且无默认值」的入参，必须被每个引用方 ref 步的实参绑定覆盖。
     * 纯逻辑可单测；引用方查询依赖 testCaseService。
     */
    void validateSignature(String projectId, String groupId, String newParamsJson) {
        List<String> requiredNoDefault = requiredParamNames(newParamsJson);
        if (requiredNoDefault.isEmpty()) return;
        List<TestCase> cases = testCaseService.lambdaQuery()
                .eq(TestCase::getProjectId, projectId)
                .isNotNull(TestCase::getSteps).list();
        List<String> broken = new ArrayList<>();
        for (TestCase tc : cases) {
            List<Map<String, Object>> bindingsList = Steps.refBindingsForAsset(tc.getSteps(), groupId);
            if (bindingsList.isEmpty()) continue;
            for (Map<String, Object> bindings : bindingsList) {
                for (String req : requiredNoDefault) {
                    Object v = bindings.get(req);
                    if (v == null || String.valueOf(v).isEmpty()) {
                        broken.add(tc.getName() + "（缺入参 " + req + "）");
                        break;
                    }
                }
            }
        }
        if (!broken.isEmpty()) {
            throw new IllegalArgumentException("入参签名变更导致以下用例绑定失效：" + String.join("、", broken));
        }
    }

    /** 解析入参声明，返回必填且无默认值的入参名。 */
    static List<String> requiredParamNames(String paramsJson) {
        List<String> names = new ArrayList<>();
        if (paramsJson == null || paramsJson.isBlank()) return names;
        try {
            List<Map<String, Object>> params = MAPPER.readValue(paramsJson, LIST_TYPE);
            for (Map<String, Object> param : params) {
                boolean required = Boolean.TRUE.equals(param.get("required"))
                        || "true".equalsIgnoreCase(String.valueOf(param.get("required")));
                Object def = param.get("def");
                boolean hasDefault = def != null && !String.valueOf(def).isEmpty();
                String name = String.valueOf(param.get("name"));
                if (required && !hasDefault && name != null && !name.isEmpty() && !"null".equals(name)) {
                    names.add(name);
                }
            }
        } catch (Exception ignored) {
            // 非法 JSON 视为无签名约束
        }
        return names;
    }
}