package com.smarttesting.platform.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/**
 * 定时任务专用线程池。
 *
 * 仅用于定时任务的批次收口等待（{@code ScheduledTaskRunWatcher}），
 * 不复用 @Async 默认执行器，避免与既有的计划执行/报告监控互相挤占。
 */
@Configuration
public class SchedulingPoolConfig {

    @Bean(name = "scheduledTaskExecutor")
    public ThreadPoolTaskExecutor scheduledTaskExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(8);
        executor.setQueueCapacity(50);
        executor.setThreadNamePrefix("sched-run-");
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(30);
        executor.initialize();
        return executor;
    }
}
