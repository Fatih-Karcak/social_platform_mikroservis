package com.socialplatform.media_service.config;

import com.socialplatform.media_service.service.StorageService;
import jakarta.annotation.PostConstruct;
import org.springframework.stereotype.Component;

@Component
public class StorageInitializer {

    private final StorageService storageService;

    public StorageInitializer(StorageService storageService) {
        this.storageService = storageService;
    }

    @PostConstruct
    public void init() {
        storageService.ensureBucketExists();
    }
}
