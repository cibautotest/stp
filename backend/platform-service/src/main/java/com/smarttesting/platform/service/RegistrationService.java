package com.smarttesting.platform.service;

import com.smarttesting.platform.entity.Project;
import com.smarttesting.platform.entity.User;
import com.smarttesting.platform.model.RegisterRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 登录页自助注册服务
 *
 * 约定：
 * - 校验失败（密码不一致/项目无效）抛 IllegalArgumentException → 控制器映射 400；
 * - 用户名重复抛 IllegalStateException → 控制器映射 409；
 * - 新用户角色固定 general、状态默认启用，项目权限按提交的项目 ID 全量分配。
 */
@Service
public class RegistrationService {

    @Resource
    private UserService userService;

    @Resource
    private ProjectService projectService;

    /**
     * 创建新用户并分配所属项目
     *
     * @param request 注册请求（已通过 Bean Validation）
     * @return 创建成功的用户（密码已加密，不含明文）
     */
    @Transactional(rollbackFor = Exception.class)
    public User register(RegisterRequest request) {
        if (!passwordsMatch(request.getPassword(), request.getConfirmPassword())) {
            throw new IllegalArgumentException("两次输入的密码不一致");
        }

        String username = normalizeUsername(request.getUsername());
        if (username == null || username.isEmpty()) {
            throw new IllegalArgumentException("用户名不能为空");
        }
        if (userService.getByUsername(username) != null) {
            throw new IllegalStateException("用户名已存在");
        }

        List<String> projectIds = normalizeProjectIds(request.getProjectIds());
        if (projectIds.isEmpty()) {
            throw new IllegalArgumentException("请至少选择一个所属项目");
        }
        List<Project> matched = projectService.listActiveByIds(projectIds);
        Set<String> matchedIds = matched.stream().map(Project::getId).collect(Collectors.toSet());
        if (matchedIds.size() != projectIds.size()) {
            throw new IllegalArgumentException("所属项目不存在或已删除，请重新选择");
        }

        User user = new User();
        user.setUsername(username);
        user.setDisplayName(username);
        user.setRole("general");
        user.setStatus(1);
        userService.registerUser(user, request.getPassword(), projectIds);
        return user;
    }

    /**
     * 两次密码是否一致（null 视为不一致）
     */
    static boolean passwordsMatch(String password, String confirmPassword) {
        return password != null && password.equals(confirmPassword);
    }

    /**
     * 用户名去首尾空白
     */
    static String normalizeUsername(String username) {
        return username == null ? null : username.trim();
    }

    /**
     * 项目 ID 规范化：去 null、去空白、去重并保持提交顺序
     */
    public static List<String> normalizeProjectIds(List<String> rawIds) {
        if (rawIds == null || rawIds.isEmpty()) {
            return new ArrayList<>();
        }
        LinkedHashSet<String> unique = new LinkedHashSet<>();
        for (String rawId : rawIds) {
            if (rawId == null) {
                continue;
            }
            String trimmed = rawId.trim();
            if (!trimmed.isEmpty()) {
                unique.add(trimmed);
            }
        }
        return new ArrayList<>(unique);
    }
}
