package com.socialplatform.media_service.config;

import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.ThreadPoolExecutor;

public class AsyncConfig {

    @Bean(name = "thumbnailExecutor")
    public ThreadPoolTaskExecutor thumbnailExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(4);
        executor.setQueueCapacity(50);
        executor.setThreadNamePrefix("thumbnail-");
        executor.initialize();
        return executor;
    }



}
