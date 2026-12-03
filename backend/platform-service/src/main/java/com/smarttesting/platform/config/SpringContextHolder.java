package com.smarttesting.platform.config;

import org.springframework.beans.BeansException;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationContextAware;
import org.springframework.stereotype.Component;

/**
 * 静态 ApplicationContext 持有者。
 *
 * Quartz Job 由 Quartz 实例化，不保证经过 Spring 的自动装配链路，
 * 统一通过这里取 Bean，避免 Job 内注入为 null。
 */
@Component
public class SpringContextHolder implements ApplicationContextAware {

    private static volatile ApplicationContext context;

    @Override
    public void setApplicationContext(ApplicationContext applicationContext) throws BeansException {
        SpringContextHolder.context = applicationContext;
    }

    public static <T> T getBean(Class<T> type) {
        ApplicationContext current = context;
        if (current == null) {
            throw new IllegalStateException("ApplicationContext 尚未初始化");
        }
        return current.getBean(type);
    }
}
