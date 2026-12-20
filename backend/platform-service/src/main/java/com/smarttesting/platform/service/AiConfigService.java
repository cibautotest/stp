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
     * 解析随执行请求下发的执行模型：已配置（执行模型名称非空）时返回四项配置，否则返回 null（不下发，执行端沿用自身配置）。
     * 组装执行请求的各条路径共用这一个方法。
     */
    public ExecuteRequest.ExecutionModel resolveExecutionModel() {
        return toExecutionModel(getCurrentConfig());
    }

    /** 纯函数：由配置行得到执行模型负载，未配置返回 null */
    static ExecuteRequest.ExecutionModel toExecutionModel(AiConfig config) {
        if (config == null || isBlank(config.getExecModelName())) {
            return null;
        }
        return new ExecuteRequest.ExecutionModel(
                config.getExecBaseUrl(),
                config.getExecApiKey(),
                config.getExecModelName(),
                config.getExecModelFamily());
    }

    /**
     * 平台节点链路使用的执行模型：容器里没有引擎自己的模型配置，必须由平台下发。
     * 未单独配置执行模型时回退为生成模型配置；两者都没有返回 null（提交时报错）。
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
