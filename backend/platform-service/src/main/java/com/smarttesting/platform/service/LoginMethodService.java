package com.smarttesting.platform.service;

import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.smarttesting.platform.entity.LoginMethod;
import com.smarttesting.platform.entity.TestCase;
import com.smarttesting.platform.mapper.LoginMethodMapper;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.time.LocalDateTime;
import java.util.List;

@Service
public class LoginMethodService extends ServiceImpl<LoginMethodMapper, LoginMethod> {
    @Resource private TestCaseService testCaseService;
    @Resource private EnvironmentService environmentService;

    public List<LoginMethod> listByProject(String projectId) {
        List<LoginMethod> methods = lambdaQuery().eq(LoginMethod::getProjectId, projectId)
                .orderByAsc(LoginMethod::getCreatedAt).list();
        // 缓存内容只在执行时下发给执行端，业务接口不返回
        methods.forEach(method -> method.setCacheContent(null));
        return methods;
    }

    public void createMethod(LoginMethod method) {
        // projectId 必填校验从实体注解移到此处：更新接口允许缺省（沿用原值），创建仍必须指定项目
        if (method.getProjectId() == null || method.getProjectId().isBlank()) {
            throw new IllegalArgumentException("projectId is required");
        }
        if (!"none".equals(method.getType()) && !"cas".equals(method.getType()) && !"local".equals(method.getType())) {
            throw new IllegalArgumentException("type 必须是 none / cas / local 之一");
        }
        if (method.getCacheStatus() == null || method.getCacheStatus().isBlank()) {
            method.setCacheStatus("uncached");
        }
        if (method.getEnabled() == null) {
            method.setEnabled(1);
        }
        // 缓存内容只能由执行端通过内部回传接口写入，创建时忽略客户端传入的值
        method.setCacheContent(null);
        method.setCreatedAt(LocalDateTime.now());
        method.setUpdatedAt(LocalDateTime.now());
        save(method);
    }

    public void updateMethod(LoginMethod method) {
        LoginMethod existing = getById(method.getId());
        if (existing == null) {
            throw new IllegalArgumentException("登录方式不存在");
        }
        // 更新请求未带 projectId 时沿用原值（详情页只提交业务字段）
        if (method.getProjectId() == null || method.getProjectId().isBlank()) {
            method.setProjectId(existing.getProjectId());
        }
        // enabled 未提交（null）时保持原值：updateById 默认忽略 null 字段
        // 登录核心信息变更 → 旧缓存（login_{id}）必然失效：状态重置为 uncached，并清空平台保存的缓存内容
        boolean loginContentChanged = hasLoginContentChanged(existing, method);
        if (loginContentChanged) {
            method.setCacheStatus("uncached");
        }
        // 更新请求中携带的缓存内容一律忽略（只能由执行端回传写入）
        method.setCacheContent(null);
        method.setUpdatedAt(LocalDateTime.now());
        if (loginContentChanged) {
            // 按主键更新会跳过 null 字段，清空缓存内容需要在更新语句里显式置空（写法与 EnvironmentService 清空默认账户一致）
            baseMapper.update(method, new UpdateWrapper<LoginMethod>()
                    .eq("id", method.getId())
                    .set("cache_content", null));
        } else {
            updateById(method);
        }
    }

    /** 覆盖登录缓存内容（仅由执行引擎通过内部回传接口调用） */
    public void updateCacheContent(String id, String cacheContent) {
        baseMapper.update(null, new UpdateWrapper<LoginMethod>()
                .eq("id", id)
                .set("cache_content", cacheContent));
    }

    /**
     * 判断登录核心字段是否有变化（提交值为 null 表示不修改，对齐 MyBatis-Plus updateById 非 null 更新语义）。
     * 纯函数，可单测。
     */
    static boolean hasLoginContentChanged(LoginMethod oldM, LoginMethod newM) {
        return fieldChanged(oldM.getType(), newM.getType())
                || fieldChanged(oldM.getLoginUrl(), newM.getLoginUrl())
                || fieldChanged(oldM.getUsername(), newM.getUsername())
                || fieldChanged(oldM.getPassword(), newM.getPassword())
                || fieldChanged(oldM.getStepsNlp(), newM.getStepsNlp())
                || fieldChanged(oldM.getYamlScript(), newM.getYamlScript());
    }

    private static boolean fieldChanged(String oldVal, String newVal) {
        if (newVal == null) return false;
        return !newVal.equals(oldVal);
    }

    public void updateCacheStatus(String id, String status) {
        if (!"uncached".equals(status) && !"cached".equals(status)) {
            throw new IllegalArgumentException("status 必须是 uncached / cached");
        }
        LoginMethod m = new LoginMethod();
        m.setId(id);
        m.setCacheStatus(status);
        m.setUpdatedAt(LocalDateTime.now());
        updateById(m);
    }

    public void deleteMethod(String id) {
        LoginMethod method = getById(id);
        if (method == null) throw new IllegalArgumentException("登录方式不存在");
        long caseCount = testCaseService.lambdaQuery().eq(TestCase::getLoginMethodId, id).count();
        if (caseCount > 0) throw new IllegalArgumentException("该登录方式已被测试用例引用，无法删除");
        // 被环境设为默认账户：清空引用后再删除
        environmentService.clearDefaultLogin(id);
        removeById(id);
    }
}
