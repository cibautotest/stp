package com.smarttesting.platform.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smarttesting.platform.entity.Environment;
import com.smarttesting.platform.entity.LoginMethod;
import com.smarttesting.platform.entity.Project;
import com.smarttesting.platform.entity.TestCase;
import com.smarttesting.platform.mapper.EnvironmentMapper;
import com.smarttesting.platform.mapper.LoginMethodMapper;
import com.smarttesting.platform.mapper.ProjectMapper;
import com.smarttesting.platform.mapper.TestCaseMapper;
import com.smarttesting.platform.util.VariablePath;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 项目测试环境：环境归属项目，是一张变量表（baseUrl + 嵌套 JSON 变量），供用例与登录方式通过 ${路径} 占位符引用。
 * 变量模型见 openspec/changes/nested-variable-paths/design.md D1；扁平化由 {@link VariablePath} 负责。
 * 说明：查询统一使用字符串列的 QueryWrapper（不依赖 MP lambda 缓存），便于单测 Mock。
 */
@Service
public class EnvironmentService extends ServiceImpl<EnvironmentMapper, Environment> {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Resource
    private ProjectMapper projectMapper;

    @Resource
    private TestCaseMapper testCaseMapper;

    @Resource
    private LoginMethodMapper loginMethodMapper;

    public List<Environment> listByProject(String projectId) {
        return baseMapper.selectList(new QueryWrapper<Environment>().eq("project_id", projectId).orderByAsc("created_at"));
    }

    public Environment createEnvironment(Environment env) {
        if (env == null || env.getProjectId() == null || env.getProjectId().isBlank()) {
            throw new IllegalArgumentException("projectId is required");
        }
        if (env.getName() == null || env.getName().isBlank()) {
            throw new IllegalArgumentException("name is required");
        }
        env.setName(env.getName().trim());
        if (count(new QueryWrapper<Environment>().eq("project_id", env.getProjectId()).eq("name", env.getName())) > 0) {
            throw new IllegalArgumentException("环境名称已存在: " + env.getName());
        }
        env.setVariables(normalizeVariables(env.getVariables()));
        env.setDefaultLoginMethodId(requireOwnedLogin(env.getProjectId(), env.getDefaultLoginMethodId()));
        env.setId(null);
        env.setDeleted(0);
        save(env);
        return env;
    }

    public Environment updateEnvironment(Environment patch) {
        if (patch == null || patch.getId() == null) throw new IllegalArgumentException("id is required");
        Environment existing = getById(patch.getId());
        if (existing == null) throw new IllegalArgumentException("环境不存在");
        if (patch.getProjectId() != null && !patch.getProjectId().equals(existing.getProjectId())) {
            throw new IllegalArgumentException("不允许修改环境所属项目");
        }
        String name = patch.getName() != null && !patch.getName().isBlank() ? patch.getName().trim() : existing.getName();
        if (!name.equals(existing.getName())
                && count(new QueryWrapper<Environment>().eq("project_id", existing.getProjectId()).eq("name", name)) > 0) {
            throw new IllegalArgumentException("环境名称已存在: " + name);
        }
        existing.setName(name);
        if (patch.getDescription() != null) existing.setDescription(patch.getDescription());
        if (patch.getBaseUrl() != null) existing.setBaseUrl(patch.getBaseUrl().trim());
        if (patch.getVariables() != null) existing.setVariables(normalizeVariables(patch.getVariables()));
        // 默认登录账户：null = 不改；空串 = 清除；非空 = 校验后覆盖
        String previousDefaultLogin = existing.getDefaultLoginMethodId();
        if (patch.getDefaultLoginMethodId() != null) {
            existing.setDefaultLoginMethodId(requireOwnedLogin(existing.getProjectId(), patch.getDefaultLoginMethodId()));
        }
        updateById(existing);
        // updateById 忽略 null 字段：清除默认账户必须显式置空才能落库
        if (previousDefaultLogin != null && existing.getDefaultLoginMethodId() == null) {
            baseMapper.update(null, new UpdateWrapper<Environment>()
                    .eq("id", existing.getId())
                    .set("default_login_method_id", null));
        }
        return existing;
    }

    /**
     * 校验并规范化环境的默认登录账户：空白 → null；非空 → 必须存在且属于该项目，否则 IllegalArgumentException（→ 400）。
     */
    private String requireOwnedLogin(String projectId, String loginMethodId) {
        if (loginMethodId == null || loginMethodId.isBlank()) return null;
        String id = loginMethodId.trim();
        LoginMethod login = loginMethodMapper.selectById(id);
        if (login == null || !projectId.equals(login.getProjectId())) {
            throw new IllegalArgumentException("登录账户不存在或不属于该项目: " + id);
        }
        return id;
    }

    /**
     * 用例执行时的登录账户：用例直绑账户（test_cases.login_method_id）> 用例所属环境的默认账户 > null（不注入登录负载）。
     * 环境不存在或已删除 → null，不阻断执行。
     */
    public String resolveCaseLoginMethodId(String caseLoginMethodId, String caseEnvironmentId) {
        if (caseLoginMethodId != null && !caseLoginMethodId.isBlank()) return caseLoginMethodId;
        if (caseEnvironmentId == null || caseEnvironmentId.isBlank()) return null;
        Environment env = getById(caseEnvironmentId.trim());
        String defaultId = env == null ? null : env.getDefaultLoginMethodId();
        return defaultId == null || defaultId.isBlank() ? null : defaultId;
    }

    /** 登录账户被删除时，清空各环境对该账户的默认账户引用 */
    public void clearDefaultLogin(String loginMethodId) {
        baseMapper.update(null, new UpdateWrapper<Environment>()
                .eq("default_login_method_id", loginMethodId)
                .set("default_login_method_id", null));
    }

    /** 删除环境；引用它的用例（environment_id）与项目当前环境一并置空 */
    public void deleteEnvironment(String id) {
        // 直接走 Mapper：ServiceImpl.removeById 依赖 TableInfo，保持可在无容器环境下单测
        baseMapper.deleteById(id);
        testCaseMapper.update(null, new UpdateWrapper<TestCase>()
                .eq("environment_id", id)
                .set("environment_id", null));
        projectMapper.update(null, new UpdateWrapper<Project>()
                .eq("last_environment_id", id)
                .set("last_environment_id", null));
    }

    /**
     * 设置项目当前环境（项目共享一份）：environmentId 为空 → 清除；非空 → 必须存在且属于该项目。
     * 项目是否存在由调用方校验。
     */
    public void setProjectLastEnvironment(String projectId, String environmentId) {
        String target = null;
        if (environmentId != null && !environmentId.isBlank()) {
            Environment env = getById(environmentId.trim());
            if (env == null || !projectId.equals(env.getProjectId())) {
                throw new IllegalArgumentException("环境不存在或不属于该项目: " + environmentId);
            }
            target = env.getId();
        }
        projectMapper.update(null, new UpdateWrapper<Project>()
                .eq("id", projectId)
                .set("last_environment_id", target));
    }

    /**
     * 解析执行环境：指定 ID 非空 → 必须存在且属于该项目（否则 IllegalArgumentException → 400）；
     * 未指定 → null（不使用环境，参数取默认值）。调试 / 预览 / 批量覆盖等没有"用例字段"可依据的场景用本方法。
     */
    public Environment resolveEffective(String projectId, String environmentId) {
        if (environmentId == null || environmentId.isBlank()) return null;
        return requireOwned(projectId, environmentId.trim());
    }

    /**
     * 用例执行环境：请求指定 > 用例字段（test_cases.environment_id，仅对该用例生效）> 无环境。
     * 请求指定的环境非法 → IllegalArgumentException（400）；用例字段指向已删除的环境 → 按无环境处理，不阻断执行。
     */
    public Environment resolveForCase(String projectId, String requestedId, String caseEnvironmentId) {
        if (requestedId != null && !requestedId.isBlank()) return resolveEffective(projectId, requestedId);
        if (caseEnvironmentId == null || caseEnvironmentId.isBlank()) return null;
        Environment env = getById(caseEnvironmentId.trim());
        if (env == null || (projectId != null && !projectId.equals(env.getProjectId()))) return null;
        return env;
    }

    /** 保存用例时的环境字段：空 → null；存在且属于项目 → 去空格后的 ID；否则 IllegalArgumentException（400） */
    public String normalizeCaseEnvironment(String projectId, String environmentId) {
        if (environmentId == null || environmentId.isBlank()) return null;
        String id = environmentId.trim();
        requireOwned(projectId, id);
        return id;
    }

    private Environment requireOwned(String projectId, String environmentId) {
        Environment env = getById(environmentId);
        if (env == null || (projectId != null && !projectId.equals(env.getProjectId()))) {
            throw new IllegalArgumentException("环境不存在或不属于该项目: " + environmentId);
        }
        return env;
    }

    /**
     * 环境变量扁平路径表（path → 叶子字符串）。嵌套对象由 {@link VariablePath#flatten} 展开；
     * null / 空对象 / 空数组不产生条目；baseUrl 字段并入，variables.baseUrl 优先。
     */
    public static Map<String, String> variablesOf(Environment env) {
        Map<String, String> vars = new LinkedHashMap<>();
        if (env == null) return vars;
        if (env.getBaseUrl() != null && !env.getBaseUrl().isBlank()) vars.put("baseUrl", env.getBaseUrl().trim());
        if (env.getVariables() != null && !env.getVariables().isBlank()) {
            // 先归一化（标量叶子统一字符串）再展开；variables 中的同名键（含 baseUrl）覆盖 base_url 字段
            vars.putAll(VariablePath.flatten(VariablePath.normalize(parseRoot(env.getVariables()))));
        }
        return vars;
    }

    /**
     * 校验并规范化嵌套变量 JSON：顶层对象、key 合法、结构上限，并把所有标量叶子统一转成字符串
     * （`null` → `"null"`，空对象 / 空数组保持原结构）；空值返回 null。
     */
    public static String normalizeVariables(String json) {
        if (json == null || json.isBlank()) return null;
        if (json.length() > VariablePath.MAX_JSON_LENGTH) {
            throw new IllegalArgumentException("环境变量 JSON 长度不能超过 " + VariablePath.MAX_JSON_LENGTH);
        }
        Object root = VariablePath.normalize(parseRoot(json));
        VariablePath.validate(root);
        String text = toJson(root);
        if (text.length() > VariablePath.MAX_JSON_LENGTH) {
            throw new IllegalArgumentException("环境变量 JSON 长度不能超过 " + VariablePath.MAX_JSON_LENGTH);
        }
        return text;
    }

    /** 解析变量 JSON（对象 / 数组 / 标量均可，由调用方校验）；非法 JSON 抛 IllegalArgumentException */
    public static Object parseRoot(String json) {
        try {
            Object root = MAPPER.readValue(json, Object.class);
            if (root == null) throw new IllegalArgumentException("环境变量必须是 JSON 对象");
            return root;
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("环境变量必须是合法的 JSON 对象");
        }
    }

    private static String toJson(Object root) {
        try {
            return MAPPER.writeValueAsString(root);
        } catch (Exception e) {
            throw new IllegalArgumentException("环境变量序列化失败", e);
        }
    }
}
