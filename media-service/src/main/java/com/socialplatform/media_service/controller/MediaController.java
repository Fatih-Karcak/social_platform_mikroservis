package com.socialplatform.media_service.controller;
import com.socialplatform.media_service.dto.MediaAssetResponse;
import com.socialplatform.media_service.service.MediaService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;

import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/media")
public class MediaController {

    private final MediaService mediaService;

    public MediaController(MediaService mediaService) {
        this.mediaService = mediaService;
    }

    @PostMapping(consumes = "multipart/form-data")
    public ResponseEntity<MediaAssetResponse> upload(@RequestParam("file") MultipartFile file,
                                                     Authentication auth) {
        UUID ownerId = (UUID) auth.getPrincipal();
        return ResponseEntity.status(HttpStatus.CREATED).body(mediaService.upload(ownerId, file));
    }

    @GetMapping("/{id}")
    public MediaAssetResponse getById(@PathVariable UUID id) {
        return mediaService.getById(id);
    }
}