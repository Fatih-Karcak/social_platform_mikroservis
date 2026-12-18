package com.socialplatform.media_service.service;

import io.minio.*;
import io.minio.errors.ErrorResponseException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.ByteArrayInputStream;
import java.io.InputStream;

/** MinIO (S3 uyumlu) erişimi. Bucket PRIVATE kalır; içerik yalnızca media-service üzerinden sunulur. */
@Service
public class StorageService {

    private final MinioClient minioClient;
    private final String bucketName;

    public StorageService(MinioClient minioClient, @Value("${minio.bucket-name}") String bucketName) {
        this.minioClient = minioClient;
        this.bucketName = bucketName;
    }

    public void ensureBucketExists() {
        try {
            boolean exists = minioClient.bucketExists(BucketExistsArgs.builder().bucket(bucketName).build());
            if (!exists) {
                minioClient.makeBucket(MakeBucketArgs.builder().bucket(bucketName).build());
            }
        } catch (Exception e) {
            throw new IllegalStateException("MinIO bucket kontrolü başarısız", e);
        }
    }

    public void put(String key, byte[] data, String contentType) {
        try (InputStream is = new ByteArrayInputStream(data)) {
            minioClient.putObject(PutObjectArgs.builder()
                    .bucket(bucketName)
                    .object(key)
                    .stream(is, data.length, -1)
                    .contentType(contentType)
                    .build());
        } catch (Exception e) {
            throw new IllegalStateException("Dosya yüklenemedi: " + key, e);
        }
    }

    public byte[] get(String key) {
        try (InputStream is = minioClient.getObject(GetObjectArgs.builder().bucket(bucketName).object(key).build())) {
            return is.readAllBytes();
        } catch (Exception e) {
            throw new IllegalStateException("Dosya okunamadı: " + key, e);
        }
    }

    /** Akış olarak döner; çağıran kapatmalıdır. Büyük dosyaları belleğe almadan sunmak için. */
    public InputStream stream(String key) {
        try {
            return minioClient.getObject(GetObjectArgs.builder().bucket(bucketName).object(key).build());
        } catch (ErrorResponseException e) {
            throw new IllegalStateException("Nesne bulunamadı: " + key, e);
        } catch (Exception e) {
            throw new IllegalStateException("Dosya okunamadı: " + key, e);
        }
    }

    public void delete(String key) {
        try {
            minioClient.removeObject(RemoveObjectArgs.builder().bucket(bucketName).object(key).build());
        } catch (Exception e) {
            throw new IllegalStateException("Dosya silinemedi: " + key, e);
        }
    }
}
