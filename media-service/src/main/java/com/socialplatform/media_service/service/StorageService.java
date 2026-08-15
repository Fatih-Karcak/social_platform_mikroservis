package com.socialplatform.media_service.service;
import io.minio.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.InputStream;

@Service
public class StorageService {

    private final MinioClient minioClient;
    private final String bucketName;
    private final String publicEndpoint;

    public StorageService(MinioClient minioClient,
                          @Value("${minio.bucket-name}") String bucketName,
                          @Value("${minio.public-endpoint}") String publicEndpoint) {
        this.minioClient = minioClient;
        this.bucketName = bucketName;
        this.publicEndpoint = publicEndpoint;
    }

    // Uygulama başlarken bucket'ın var olduğundan emin ol
    public void ensureBucketExists() {
        try {
            boolean exists = minioClient.bucketExists(
                    BucketExistsArgs.builder().bucket(bucketName).build());
            if (!exists) {
                minioClient.makeBucket(MakeBucketArgs.builder().bucket(bucketName).build());
            }
        } catch (Exception e) {
            throw new IllegalStateException("MinIO bucket kontrolü başarısız", e);
        }
    }

    public void upload(String key, MultipartFile file) {
        try (InputStream is = file.getInputStream()) {
            minioClient.putObject(PutObjectArgs.builder()
                    .bucket(bucketName)
                    .object(key)
                    .stream(is, file.getSize(), -1)
                    .contentType(file.getContentType())
                    .build());
        } catch (Exception e) {
            throw new IllegalStateException("Dosya yüklenemedi: " + key, e);
        }
    }

    public void uploadBytes(String key, byte[] data, String contentType) {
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

    public byte[] download(String key) {
        try (InputStream is = minioClient.getObject(
                GetObjectArgs.builder().bucket(bucketName).object(key).build())) {
            return is.readAllBytes();
        } catch (Exception e) {
            throw new IllegalStateException("Dosya indirilemedi: " + key, e);
        }
    }

    public String getPublicUrl(String key) {
        return publicEndpoint + "/" + bucketName + "/" + key;
    }








}
