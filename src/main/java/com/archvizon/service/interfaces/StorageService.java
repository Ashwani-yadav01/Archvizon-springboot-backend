package com.archvizon.service.interfaces;

import org.springframework.core.io.Resource;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Map;

public interface StorageService {

    record HeadResult(boolean exists, Long contentLength, String contentType) {}

    record ResolvedDownload(String presignedUrl, Resource resource, Long size) {}

    boolean isS3Configured();

    Map<String, Object> getStorageInfo();

    Path getFilePath(String storageKey);

    boolean fileExists(String storageKey);

    boolean objectExists(String storageKey);

    String buildProjectStorageKey(String projectId, String originalName);

    String storeProjectFile(String projectId, MultipartFile file) throws IOException;

    String saveBuffer(String storageKey, byte[] buffer, String mimeType) throws IOException;

    byte[] getBuffer(String storageKey) throws IOException;

    HeadResult headObject(String storageKey);

    byte[] readRangeBuffer(String storageKey, long start, long end) throws IOException;

    String createPresignedUploadUrl(String storageKey, String contentType, int expiresInSeconds);

    String createPresignedDownloadUrl(String storageKey, String originalName, String disposition, String mimeType, int expiresInSeconds);

    ResolvedDownload resolveDownloadOrStream(String storageKey, String originalName, String disposition, String mimeType, String missingMessage);

    boolean deleteFile(String storageKey);

    Resource loadAsResource(String storageKey);
}
