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
import com.smarttesting.platform.util.CaseVariables;
import com.smarttesting.platform.util.VariablePath;
import com.smarttesting.platform.util.VariableSources;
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
    /** 域名解析映射专用：开启严格重复键检测，避免 JSON 里同域名写两次被静默覆盖 */
    private static final ObjectMapper HOST_MAPPER = new ObjectMapper()
            .enable(com.fasterxml.jackson.core.JsonParser.Feature.STRICT_DUPLICATE_DETECTION);
    /** 单环境域名解析映射上限 */
    public static final int MAX_HOST_MAPPING_ENTRIES = 100;
    private static final java.util.regex.Pattern HOST_LABEL =
            java.util.regex.Pattern.compile("[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?");
    private static final java.util.regex.Pattern IPV4 =
            java.util.regex.Pattern.compile("(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)(\\.(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)){3}");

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
        env.setHostMapping(normalizeHostMapping(env.getHostMapping()));
        env.setVariableSources(alignVariableSources(env, VariableSources.parse(env.getVariableSources())));
        env.setDefaultLoginMethodId(requireOwnedLogin(env.getProjectId(), env.getDefaultLoginMethodId()));
        requireBaseUrl(env);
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
        // 变量来源：请求带了就按请求的，否则沿用已有记录；保存前统一与变量树对齐（删掉的不留，新加的按手工）
        Map<String, String> sources = patch.getVariableSources() != null
                ? VariableSources.parse(patch.getVariableSources()) : VariableSources.parse(existing.getVariableSources());
        if (patch.getVariables() != null) existing.setVariables(normalizeVariables(patch.getVariables()));
        String previousHostMapping = existing.getHostMapping();
        if (patch.getHostMapping() != null) existing.setHostMapping(normalizeHostMapping(patch.getHostMapping()));
        existing.setVariableSources(alignVariableSources(existing, sources));
        // 默认登录账户：null = 不改；空串 = 清除；非空 = 校验后覆盖
        String previousDefaultLogin = existing.getDefaultLoginMethodId();
        if (patch.getDefaultLoginMethodId() != null) {
            existing.setDefaultLoginMethodId(requireOwnedLogin(existing.getProjectId(), patch.getDefaultLoginMethodId()));
        }
        requireBaseUrl(existing);
        updateById(existing);
        // updateById 忽略 null 字段：清除默认账户 / 清空域名解析映射必须显式置空才能落库
        if (previousDefaultLogin != null && existing.getDefaultLoginMethodId() == null) {
            baseMapper.update(null, new UpdateWrapper<Environment>()
                    .eq("id", existing.getId())
                    .set("default_login_method_id", null));
        }
        if (previousHostMapping != null && existing.getHostMapping() == null) {
            baseMapper.update(null, new UpdateWrapper<Environment>()
                    .eq("id", existing.getId())
                    .set("host_mapping", null));
        }
        return existing;
    }

    /**
     * 环境地址必填：按合并后的最终状态校验（baseUrl 字段或 variables.baseUrl 任一非空即可），
     * 不满足则 IllegalArgumentException（→ 400）。存量数据不受影响，仅拦截新建 / 更新。
     */
    private void requireBaseUrl(Environment env) {
        String baseUrl = variablesOf(env).get("baseUrl");
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new IllegalArgumentException("环境地址（baseUrl）不能为空");
        }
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
     * 往环境里新增一个顶层变量（AI 优化给出的"新变量建议"由用户确认后调用）。
     * 变量名非法、与现有变量重名时抛 IllegalArgumentException（→ 400）。
     */
    public Environment putVariable(String id, String name, String value) {
        return putVariable(id, name, value, VariableSources.MANUAL);
    }

    /**
     * 往环境里新增一个顶层变量并记录来源（AI 优化给出的"新变量建议"由用户确认后调用）。
     * 变量名非法、与现有变量重名时抛 IllegalArgumentException（→ 400）。
     */
    public Environment putVariable(String id, String name, String value, String source) {
        Environment existing = id == null ? null : getById(id);
        if (existing == null) throw new IllegalArgumentException("环境不存在");
        String key = name == null ? "" : name.trim();
        String reason = VariablePath.invalidReason(key);
        if (reason != null) throw new IllegalArgumentException("变量名不合法：" + reason);
        if (key.contains(".") || key.contains("[")) throw new IllegalArgumentException("新变量名只能是顶层名称，不能包含 . 或 [n]");
        if (!key.matches("[A-Za-z_][A-Za-z0-9_]*")) throw new IllegalArgumentException("变量名不合法：只能用字母、数字、下划线，且不能以数字开头");
        if (variablesOf(existing).containsKey(key)) throw new IllegalArgumentException("变量已存在: " + key);
        Map<String, Object> root = objectRoot(existing);
        root.put(key, value == null ? "" : value);
        Map<String, String> sources = VariableSources.parse(existing.getVariableSources());
        sources.put(key, VariableSources.orManual(source));
        return saveVariables(existing, root, sources);
    }

    /** 插件导出时带回的页面数据写入结果：哪些字段新写入、哪些与环境已有取值冲突 */
    public static class PageDataImport {
        private final Environment environment;
        private final List<String> added;
        private final List<String> conflicts;

        public PageDataImport(Environment environment, List<String> added, List<String> conflicts) {
            this.environment = environment;
            this.added = added;
            this.conflicts = conflicts;
        }

        public Environment getEnvironment() { return environment; }
        public List<String> getAdded() { return added; }
        public List<String> getConflicts() { return conflicts; }
    }

    /**
     * 插件录制时收集的页面数据：写入环境的 {namespace}.{字段} 下，来源记为插件录制。
     * 环境里已经有取值的字段保留原值，不覆盖，记入 conflicts（执行时步骤里的占位符取环境里的值）。
     */
    public PageDataImport putPageData(String id, String namespace, Map<String, String> data) {
        Environment existing = id == null ? null : getById(id);
        if (existing == null) throw new IllegalArgumentException("环境不存在");
        String ns = namespace == null ? "" : namespace.trim();
        String nsReason = VariablePath.keyInvalidReason(ns);
        if (nsReason != null) throw new IllegalArgumentException("页面数据分组名不合法：" + nsReason);
        if (data == null || data.isEmpty()) throw new IllegalArgumentException("页面数据不能为空");
        Map<String, Object> root = objectRoot(existing);
        Object current = root.get(ns);
        if (current != null && !(current instanceof Map)) {
            throw new IllegalArgumentException("环境里已有同名变量，无法作为页面数据的分组：" + ns);
        }
        Map<String, Object> group = new LinkedHashMap<>();
        if (current != null) {
            @SuppressWarnings("unchecked")
            Map<String, Object> currentMap = (Map<String, Object>) current;
            group.putAll(currentMap);
        }
        Map<String, String> flat = variablesOf(existing);
        Map<String, Object> merged = new LinkedHashMap<>(root);
        merged.put(ns, group);
        Map<String, String> sources = VariableSources.parse(existing.getVariableSources());
        List<String> added = new java.util.ArrayList<>();
        List<String> conflicts = new java.util.ArrayList<>();
        for (Map.Entry<String, String> e : data.entrySet()) {
            String key = e.getKey() == null ? "" : e.getKey().trim();
            String keyReason = VariablePath.keyInvalidReason(key);
            if (keyReason != null) throw new IllegalArgumentException("页面数据字段名不合法：" + keyReason);
            String path = ns + "." + key;
            if (VariablePath.flatten(VariablePath.normalize(merged)).containsKey(path)) {
                conflicts.add(key);
                continue;
            }
            group.put(key, e.getValue() == null ? "" : e.getValue());
            sources.put(path, VariableSources.PLUGIN);
            added.add(path);
        }
        Environment saved = saveVariables(existing, merged, sources);
        return new PageDataImport(saved, added, conflicts);
    }

    private static Map<String, Object> objectRoot(Environment existing) {
        Map<String, Object> root = new LinkedHashMap<>();
        if (existing.getVariables() != null && !existing.getVariables().isBlank()) {
            Object parsed = parseRoot(existing.getVariables());
            if (!(parsed instanceof Map)) throw new IllegalArgumentException("环境变量必须是 JSON 对象");
            @SuppressWarnings("unchecked")
            Map<String, Object> parsedMap = (Map<String, Object>) parsed;
            root.putAll(parsedMap);
        }
        return root;
    }

    private Environment saveVariables(Environment existing, Map<String, Object> root, Map<String, String> sources) {
        Environment patch = new Environment();
        patch.setId(existing.getId());
        try {
            patch.setVariables(MAPPER.writeValueAsString(root));
        } catch (Exception e) {
            throw new IllegalArgumentException("环境变量写入失败");
        }
        patch.setVariableSources(VariableSources.toJson(sources));
        return updateEnvironment(patch);
    }

    /** 来源表与当前变量树对齐（baseUrl 不在变量树里，不算） */
    private static String alignVariableSources(Environment env, Map<String, String> sources) {
        Map<String, String> flat = variablesOf(env);
        flat.remove("baseUrl");
        return VariableSources.toJson(VariableSources.align(sources, flat));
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
        // case / env 是用例变量 / 环境变量的引用前缀，不能再用作顶层变量名
        String reserved = CaseVariables.reservedReason(root);
        if (reserved != null) throw new IllegalArgumentException(reserved);
        String text = toJson(root);
        if (text.length() > VariablePath.MAX_JSON_LENGTH) {
            throw new IllegalArgumentException("环境变量 JSON 长度不能超过 " + VariablePath.MAX_JSON_LENGTH);
        }
        return text;
    }

    /**
     * 校验并规范化环境域名解析映射（JSON 对象：域名 → IPv4）；空串 / null / {} 返回 null。
     * 规则：仅 IPv4；域名统一小写且必须为合法主机名；拒绝 localhost / *.localhost / host.docker.internal 与
     * 127.0.0.0/8（容器内回环地址指向容器自身）；同环境不允许重复域名；最多 {@link #MAX_HOST_MAPPING_ENTRIES} 条。
     */
    public static String normalizeHostMapping(String json) {
        if (json == null || json.isBlank()) return null;
        Object root;
        try {
            root = HOST_MAPPER.readValue(json, Object.class);
        } catch (Exception e) {
            throw new IllegalArgumentException("域名解析配置必须是合法的 JSON 对象（域名 → IPv4）");
        }
        if (!(root instanceof Map)) {
            throw new IllegalArgumentException("域名解析配置必须是 JSON 对象（域名 → IPv4）");
        }
        Map<?, ?> raw = (Map<?, ?>) root;
        if (raw.isEmpty()) return null;
        if (raw.size() > MAX_HOST_MAPPING_ENTRIES) {
            throw new IllegalArgumentException("域名解析最多配置 " + MAX_HOST_MAPPING_ENTRIES + " 条");
        }
        Map<String, String> normalized = new LinkedHashMap<>();
        int index = 0;
        for (Map.Entry<?, ?> entry : raw.entrySet()) {
            index++;
            String prefix = "域名解析第 " + index + " 条：";
            String domain = entry.getKey() == null ? "" : entry.getKey().toString().trim().toLowerCase();
            String ip = entry.getValue() instanceof String ? ((String) entry.getValue()).trim() : "";
            validateHostDomain(domain, prefix);
            validateHostIp(ip, prefix);
            if (normalized.containsKey(domain)) {
                throw new IllegalArgumentException(prefix + "域名重复：" + domain);
            }
            normalized.put(domain, ip);
        }
        return toJson(normalized);
    }

    /**
     * 读取环境里保存的域名解析映射（运行时容错：非法 JSON / 非法条目忽略，仅返回合法条目；空返回空表）。
     */
    public static Map<String, String> hostMappingOf(Environment env) {
        Map<String, String> out = new LinkedHashMap<>();
        if (env == null || env.getHostMapping() == null || env.getHostMapping().isBlank()) return out;
        try {
            Object root = MAPPER.readValue(env.getHostMapping(), Object.class);
            if (!(root instanceof Map)) return out;
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) root).entrySet()) {
                String domain = entry.getKey() == null ? "" : entry.getKey().toString().trim().toLowerCase();
                String ip = entry.getValue() instanceof String ? ((String) entry.getValue()).trim() : "";
                try {
                    validateHostDomain(domain, "");
                    validateHostIp(ip, "");
                    out.putIfAbsent(domain, ip);
                } catch (IllegalArgumentException ignored) {
                    // 非法条目跳过，不阻断执行
                }
            }
        } catch (Exception ignored) {
            return out;
        }
        return out;
    }

    private static void validateHostDomain(String domain, String prefix) {
        if (domain.isEmpty()) throw new IllegalArgumentException(prefix + "域名不能为空");
        if (domain.length() > 253) throw new IllegalArgumentException(prefix + "域名过长：" + domain);
        String[] labels = domain.split("\\.", -1);
        if (labels.length < 2) throw new IllegalArgumentException(prefix + "不是合法域名（需包含点分主机名）：" + domain);
        for (String label : labels) {
            if (!HOST_LABEL.matcher(label).matches()) {
                throw new IllegalArgumentException(prefix + "不是合法域名：" + domain);
            }
        }
        if ("localhost".equals(domain) || domain.endsWith(".localhost")) {
            throw new IllegalArgumentException(prefix + "不允许映射 localhost：" + domain);
        }
        if ("host.docker.internal".equals(domain)) {
            throw new IllegalArgumentException(prefix + "不允许覆盖 host.docker.internal（平台回调依赖）");
        }
    }

    private static void validateHostIp(String ip, String prefix) {
        if (ip.isEmpty()) throw new IllegalArgumentException(prefix + "IP 不能为空");
        if (!IPV4.matcher(ip).matches()) {
            throw new IllegalArgumentException(prefix + "仅支持 IPv4 地址：" + ip);
        }
        if (ip.startsWith("127.")) {
            throw new IllegalArgumentException(prefix + "不能映射到回环地址（容器内 127.x.x.x 指向容器自身）：" + ip);
        }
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
