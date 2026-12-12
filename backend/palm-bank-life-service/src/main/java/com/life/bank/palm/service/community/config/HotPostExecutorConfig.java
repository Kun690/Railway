package com.life.bank.palm.service.community.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.Executor;

@Configuration
public class HotPostExecutorConfig {

    public static final String CLEANUP_EXECUTOR = "hotPostCleanupExecutor";

    @Bean(name = CLEANUP_EXECUTOR)
    public Executor hotPostCleanupExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(2);
        executor.setQueueCapacity(100);
        executor.setThreadNamePrefix("hot-post-cleanup-");
        return executor;
    }
}
