package com.smarttesting.platform.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.smarttesting.platform.entity.EngineImageVersion;
import com.smarttesting.platform.mapper.EngineImageVersionMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.time.LocalDateTime;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 执行引擎镜像配置：保存完整镜像名即切换当前执行镜像。
 * 平台只把镜像名随作业下发，不通知节点拉取；节点本地没有该镜像时由节点启动失败并直接报错。
 */
@Service
public class EngineImageService {

    private static final Logger log = LoggerFactory.getLogger(EngineImageService.class);
    /** 完整镜像名（不强制带标签，由 Docker 自己解释）；限制长度与空白/控制字符，避免非法参数 */
    private static final Pattern IMAGE = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9._/:@-]{0,254}$");
    private static final Pattern VERSION = Pattern.compile("^[A-Za-z0-9_.-]{1,64}$");

    @Resource
    private EngineImageVersionMapper engineImageVersionMapper;

    /** 配置执行引擎镜像并设为当前镜像；显式传入重复版本号时抛 IllegalArgumentException */
    @Transactional(rollbackFor = Exception.class)
    public EngineImageVersion publish(String image, String version, String remark, Long userId) {
        String normalized = image == null ? "" : image.trim();
        if (!IMAGE.matcher(normalized).matches() || normalized.endsWith("/") || normalized.endsWith(":")) {
            throw new IllegalArgumentException("请输入有效的完整镜像名，如 registry.example.com/stp/execute-service:1.0.0");
        }
        String explicitVersion = version == null || version.isBlank() ? null : version.trim();
        if (explicitVersion != null && !VERSION.matcher(explicitVersion).matches()) {
            throw new IllegalArgumentException("版本号只能包含字母、数字、下划线、点和中划线，长度 1-64");
        }
        String normalizedVersion = explicitVersion != null ? explicitVersion : defaultVersion(normalized);
        if (engineImageVersionMapper.selectCount(new LambdaQueryWrapper<EngineImageVersion>()
                .eq(EngineImageVersion::getVersion, normalizedVersion)) > 0) {
            if (explicitVersion != null) {
                throw new IllegalArgumentException("镜像版本已存在: " + normalizedVersion);
            }
            String suffix = "-" + Long.toString(System.currentTimeMillis(), 36);
            int maxBase = 64 - suffix.length();
            normalizedVersion = (normalizedVersion.length() > maxBase
                    ? normalizedVersion.substring(0, maxBase) : normalizedVersion) + suffix;
        }

        engineImageVersionMapper.clearCurrent();
        EngineImageVersion row = new EngineImageVersion();
        row.setImage(normalized);
        row.setVersion(normalizedVersion);
        row.setIsCurrent(1);
        row.setPublishedBy(userId == null ? null : String.valueOf(userId));
        row.setPublishedAt(LocalDateTime.now());
        row.setRemark(remark == null || remark.isBlank() ? null : remark.trim());
        engineImageVersionMapper.insert(row);

        log.info("执行引擎镜像已配置: version={}, image={}", normalizedVersion, normalized);
        return row;
    }

    /** 当前版本的镜像地址；尚未发布时返回 null */
    public String currentImage() {
        EngineImageVersion current = engineImageVersionMapper.selectOne(new LambdaQueryWrapper<EngineImageVersion>()
                .eq(EngineImageVersion::getIsCurrent, 1)
                .orderByDesc(EngineImageVersion::getId)
                .last("LIMIT 1"));
        return current == null ? null : current.getImage();
    }

    /** 版本历史（新的在前） */
    public List<EngineImageVersion> history() {
        return engineImageVersionMapper.selectList(new LambdaQueryWrapper<EngineImageVersion>()
                .orderByDesc(EngineImageVersion::getId));
    }

    /** 镜像地址的标签部分；没有标签时返回 null */
    static String tagOf(String image) {
        int lastSlash = image.lastIndexOf('/');
        int colon = image.lastIndexOf(':');
        if (colon <= lastSlash || colon == image.length() - 1) return null;
        return image.substring(colon + 1);
    }

    /** 未单独指定版本号时的内部标识：优先取镜像标签，无标签时取镜像名最后一段 */
    static String defaultVersion(String image) {
        String tag = tagOf(image);
        String base = tag != null ? tag : image.substring(image.lastIndexOf('/') + 1);
        if (base.isEmpty()) base = "image";
        return base.length() > 64 ? base.substring(0, 64) : base;
    }
}
