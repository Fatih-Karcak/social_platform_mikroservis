package com.socialplatform.media_service.controller;

import com.socialplatform.media_service.dto.MediaAssetResponse;
import com.socialplatform.media_service.entity.MediaAsset;
import com.socialplatform.media_service.exception.MediaExceptions;
import com.socialplatform.media_service.security.AuthenticatedUser;
import com.socialplatform.media_service.service.MediaService;
import com.socialplatform.media_service.service.StorageService;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.time.Duration;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/media")
public class MediaController {

    private final MediaService mediaService;
    private final StorageService storage;

    public MediaController(MediaService mediaService, StorageService storage) {
        this.mediaService = mediaService;
        this.storage = storage;
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<MediaAssetResponse> upload(@RequestParam("file") MultipartFile file,
                                                     @AuthenticationPrincipal AuthenticatedUser user) {
        return ResponseEntity.status(HttpStatus.CREATED).body(mediaService.upload(user.id(), file));
    }

    @GetMapping("/{id}")
    public MediaAssetResponse getById(@PathVariable UUID id) {
        return mediaService.getById(id);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable UUID id, @AuthenticationPrincipal AuthenticatedUser user) {
        mediaService.delete(id, user.id());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{id}/file")
    public ResponseEntity<InputStreamResource> file(@PathVariable UUID id) {
        MediaAsset asset = mediaService.find(id);
        return serve(asset.getBucketKey(), asset.getContentType());
    }

    @GetMapping("/{id}/thumbnail")
    public ResponseEntity<InputStreamResource> thumbnail(@PathVariable UUID id) {
        MediaAsset asset = mediaService.find(id);
        if (asset.getThumbnailKey() == null) {
            throw new MediaExceptions.NotFoundException("Thumbnail henüz hazır değil");
        }
        return serve(asset.getThumbnailKey(), "image/jpeg");
    }

    private ResponseEntity<InputStreamResource> serve(String key, String contentType) {
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(contentType))
                // İçerik değişmez (yeni yükleme = yeni UUID) → agresif önbellekleme güvenli
                .cacheControl(CacheControl.maxAge(Duration.ofDays(365)).cachePublic().immutable())
                .header("X-Content-Type-Options", "nosniff")
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline")
                .header("Content-Security-Policy", "default-src 'none'; sandbox")
                .header("Cross-Origin-Resource-Policy", "same-site")
                .body(new InputStreamResource(storage.stream(key)));
    }
}
