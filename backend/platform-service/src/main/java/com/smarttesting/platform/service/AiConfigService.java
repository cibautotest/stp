package com.smarttesting.platform.service;

import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.smarttesting.platform.entity.AiConfig;
import com.smarttesting.platform.mapper.AiConfigMapper;
import com.smarttesting.platform.model.ExecuteRequest;
import org.springframework.stereotype.Service;

/**
 * AI 配置服务
 */
@Service
public class AiConfigService extends ServiceImpl<AiConfigMapper, AiConfig> {

    /**
     * 获取当前配置（表中只有一条记录）
     */
    public AiConfig getCurrentConfig() {
        return lambdaQuery().last("LIMIT 1").one();
    }

    /**
     * 解析随执行请求下发的执行模型：视觉识别模型优先，执行规划模型可选覆盖。
     * 基础四项取执行规划模型，未配置时取视觉识别模型（供执行端写入默认/规划槽位）；
     * 已配置视觉识别模型时一并带上视觉四项（执行端写入默认槽位做视觉定位、写入 insight 槽位做视觉识别）；
     * 两者都未配置返回 null（不下发，执行端沿用自身配置）。
     * 组装执行请求的各条路径共用这一个方法。
     */
    public ExecuteRequest.ExecutionModel resolveExecutionModel() {
        return toExecutionModel(getCurrentConfig());
    }

    /** 纯函数：由配置行得到执行模型负载，执行规划模型与视觉识别模型都未配置返回 null */
    static ExecuteRequest.ExecutionModel toExecutionModel(AiConfig config) {
        if (config == null) {
            return null;
        }
        boolean hasExec = !isBlank(config.getExecModelName());
        boolean hasVision = !isBlank(config.getVisionModelName());
        if (!hasExec && !hasVision) {
            return null;
        }
        // 执行规划模型未配置时，执行规划直接使用视觉识别模型
        ExecuteRequest.ExecutionModel model = hasExec
                ? new ExecuteRequest.ExecutionModel(
                        config.getExecBaseUrl(),
                        config.getExecApiKey(),
                        config.getExecModelName(),
                        config.getExecModelFamily())
                : new ExecuteRequest.ExecutionModel(
                        config.getVisionBaseUrl(),
                        config.getVisionApiKey(),
                        config.getVisionModelName(),
                        config.getVisionModelFamily());
        if (hasVision) {
            model.setVisionBaseUrl(config.getVisionBaseUrl());
            model.setVisionApiKey(config.getVisionApiKey());
            model.setVisionModelName(config.getVisionModelName());
            model.setVisionModelFamily(config.getVisionModelFamily());
        }
        return model;
    }

    /**
     * 平台节点链路使用的执行模型：容器里没有引擎自己的模型配置，必须由平台下发。
     * 未配置执行规划模型/视觉识别模型时回退为生成模型配置；都没有返回 null（提交时报错）。
     */
    public ExecuteRequest.ExecutionModel resolveExecutionModelOrFallback() {
        AiConfig config = getCurrentConfig();
        ExecuteRequest.ExecutionModel model = toExecutionModel(config);
        return model != null ? model : generationModel(config);
    }

    /** 纯函数：由生成模型配置得到执行模型负载，未配置生成模型返回 null */
    static ExecuteRequest.ExecutionModel generationModel(AiConfig config) {
        if (config == null || isBlank(config.getModelName())) return null;
        return new ExecuteRequest.ExecutionModel(
                config.getBaseUrl(), config.getApiKey(), config.getModelName(), config.getModelFamily());
    }

    private static boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }
}
