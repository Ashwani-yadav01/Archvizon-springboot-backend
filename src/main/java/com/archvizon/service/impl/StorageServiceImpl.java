package com.archvizon.service.impl;

import com.archvizon.config.AppProperties;
import com.archvizon.exception.BadRequestException;
import com.archvizon.exception.ResourceNotFoundException;
import com.archvizon.service.interfaces.StorageService;
import com.archvizon.util.FileValidationUtil;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.ResponseBytes;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3ClientBuilder;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.model.*;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;
import software.amazon.awssdk.services.s3.presigner.model.PutObjectPresignRequest;

import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.net.MalformedURLException;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class StorageServiceImpl implements StorageService {

    private final AppProperties appProperties;

    private Path rootLocation;
    private volatile S3Client s3Client;
    private volatile S3Presigner s3Presigner;

    @PostConstruct
    public void init() {
        String dir = appProperties.getUpload().getDir();
        this.rootLocation = Paths.get(StringUtils.hasText(dir) ? dir : "uploads").toAbsolutePath().normalize();
        try {
            Files.createDirectories(rootLocation);
            Files.createDirectories(rootLocation.resolve("projects"));
        } catch (IOException e) {
            log.error("Could not initialize upload directories", e);
        }
    }

    private Path getRootLocation() {
        if (rootLocation == null) {
            init();
        }
        return rootLocation;
    }

    @Override
    public boolean isS3Configured() {
        if (!"s3".equalsIgnoreCase(appProperties.getStorage().getProvider())) {
            return false;
        }
        AppProperties.S3 s3 = appProperties.getS3();
        return StringUtils.hasText(s3.getBucket())
            && StringUtils.hasText(s3.getAccessKeyId())
            && StringUtils.hasText(s3.getSecretAccessKey());
    }

    private S3Client getS3Client() {
        if (!isS3Configured()) {
            return null;
        }
        if (s3Client == null) {
            synchronized (this) {
                if (s3Client == null) {
                    AppProperties.S3 s3 = appProperties.getS3();
                    StaticCredentialsProvider creds = StaticCredentialsProvider.create(
                        AwsBasicCredentials.create(s3.getAccessKeyId(), s3.getSecretAccessKey())
                    );
                    Region region = Region.of(StringUtils.hasText(s3.getRegion()) ? s3.getRegion() : "us-east-1");
                    S3ClientBuilder builder = S3Client.builder()
                        .credentialsProvider(creds)
                        .region(region);
                    if (StringUtils.hasText(s3.getEndpoint())) {
                        builder.endpointOverride(URI.create(s3.getEndpoint().trim()));
                        builder.serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(true).build());
                    }
                    s3Client = builder.build();
                }
            }
        }
        return s3Client;
    }

    private S3Presigner getS3Presigner() {
        if (!isS3Configured()) {
            return null;
        }
        if (s3Presigner == null) {
            synchronized (this) {
                if (s3Presigner == null) {
                    AppProperties.S3 s3 = appProperties.getS3();
                    StaticCredentialsProvider creds = StaticCredentialsProvider.create(
                        AwsBasicCredentials.create(s3.getAccessKeyId(), s3.getSecretAccessKey())
                    );
                    Region region = Region.of(StringUtils.hasText(s3.getRegion()) ? s3.getRegion() : "us-east-1");
                    S3Presigner.Builder builder = S3Presigner.builder()
                        .credentialsProvider(creds)
                        .region(region);
                    if (StringUtils.hasText(s3.getEndpoint())) {
                        builder.endpointOverride(URI.create(s3.getEndpoint().trim()));
                        builder.serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(true).build());
                    }
                    s3Presigner = builder.build();
                }
            }
        }
        return s3Presigner;
    }

    @Override
    public Map<String, Object> getStorageInfo() {
        Map<String, Object> info = new LinkedHashMap<>();
        info.put("provider", isS3Configured() ? "s3" : "local");
        info.put("uploadDir", getRootLocation().toString());
        info.put("bucket", isS3Configured() ? appProperties.getS3().getBucket() : null);
        info.put("endpoint", isS3Configured() && StringUtils.hasText(appProperties.getS3().getEndpoint())
            ? appProperties.getS3().getEndpoint() : null);
        return info;
    }

    @Override
    public Path getFilePath(String storageKey) {
        if (!StringUtils.hasText(storageKey) || storageKey.indexOf('\0') >= 0) {
            throw new BadRequestException("Invalid storage key");
        }
        Path baseDir = getRootLocation();
        Path resolved = baseDir.resolve(storageKey).normalize().toAbsolutePath();
        if (!resolved.equals(baseDir) && !resolved.startsWith(baseDir)) {
            throw new BadRequestException("Invalid storage key: path traversal detected");
        }
        return resolved;
    }

    @Override
    public boolean fileExists(String storageKey) {
        if (!StringUtils.hasText(storageKey)) return false;
        Path path = getFilePath(storageKey);
        return Files.exists(path) && Files.isRegularFile(path);
    }

    @Override
    public boolean objectExists(String storageKey) {
        if (!isS3Configured()) {
            return fileExists(storageKey);
        }
        try {
            getS3Client().headObject(HeadObjectRequest.builder()
                .bucket(appProperties.getS3().getBucket())
                .key(storageKey)
                .build());
            return true;
        } catch (Exception ex) {
            return false;
        }
    }

    @Override
    public String buildProjectStorageKey(String projectId, String originalName) {
        String safeProjectId = (projectId != null ? projectId : "general").replaceAll("[^a-zA-Z0-9_-]", "");
        if (safeProjectId.isEmpty()) safeProjectId = "general";
        String safeOriginal = originalName != null ? originalName : "file";
        String ext = FileValidationUtil.getExtension(safeOriginal);
        String baseName = FileValidationUtil.getBaseName(safeOriginal).replaceAll("[^a-zA-Z0-9_-]", "_");
        if (baseName.isEmpty()) baseName = "file";
        String uniqueSuffix = System.currentTimeMillis() + "-" + Math.round(Math.random() * 1e9);
        return "projects/" + safeProjectId + "/" + baseName + "-" + uniqueSuffix + ext;
    }

    @Override
    public String storeProjectFile(String projectId, MultipartFile file) throws IOException {
        if (file == null || file.isEmpty()) {
            throw new BadRequestException("No file provided for upload");
        }
        FileValidationUtil.validateMultipartFile(file, appProperties.getUpload().getMaxSizeMb());

        String originalFilename = StringUtils.cleanPath(file.getOriginalFilename() != null ? file.getOriginalFilename() : "file");
        String storageKey = buildProjectStorageKey(projectId, originalFilename);
        String contentType = StringUtils.hasText(file.getContentType())
            ? file.getContentType()
            : "application/octet-stream";

        if (isS3Configured()) {
            byte[] bytes = file.getBytes();
            getS3Client().putObject(
                PutObjectRequest.builder()
                    .bucket(appProperties.getS3().getBucket())
                    .key(storageKey)
                    .contentType(contentType)
                    .build(),
                RequestBody.fromBytes(bytes)
            );
            return storageKey;
        }

        Path destinationFile = getFilePath(storageKey);
        Files.createDirectories(destinationFile.getParent());
        try (InputStream inputStream = file.getInputStream()) {
            Files.copy(inputStream, destinationFile, StandardCopyOption.REPLACE_EXISTING);
        }
        return storageKey;
    }

    @Override
    public String saveBuffer(String storageKey, byte[] buffer, String mimeType) throws IOException {
        getFilePath(storageKey);
        if (!isS3Configured()) {
            Path destPath = getFilePath(storageKey);
            Files.createDirectories(destPath.getParent());
            Files.write(destPath, buffer);
            return storageKey;
        }

        getS3Client().putObject(
            PutObjectRequest.builder()
                .bucket(appProperties.getS3().getBucket())
                .key(storageKey)
                .contentType(StringUtils.hasText(mimeType) ? mimeType : "application/octet-stream")
                .build(),
            RequestBody.fromBytes(buffer)
        );
        return storageKey;
    }

    @Override
    public byte[] getBuffer(String storageKey) throws IOException {
        if (!isS3Configured()) {
            return Files.readAllBytes(getFilePath(storageKey));
        }

        ResponseBytes<GetObjectResponse> bytes = getS3Client().getObjectAsBytes(
            GetObjectRequest.builder()
                .bucket(appProperties.getS3().getBucket())
                .key(storageKey)
                .build()
        );
        return bytes.asByteArray();
    }

    @Override
    public HeadResult headObject(String storageKey) {
        getFilePath(storageKey);
        if (!isS3Configured()) {
            Path filePath = getFilePath(storageKey);
            if (!Files.exists(filePath) || !Files.isRegularFile(filePath)) {
                return new HeadResult(false, null, null);
            }
            try {
                return new HeadResult(true, Files.size(filePath), "application/octet-stream");
            } catch (IOException ex) {
                return new HeadResult(false, null, null);
            }
        }

        try {
            HeadObjectResponse head = getS3Client().headObject(
                HeadObjectRequest.builder()
                    .bucket(appProperties.getS3().getBucket())
                    .key(storageKey)
                    .build()
            );
            return new HeadResult(
                true,
                head.contentLength(),
                StringUtils.hasText(head.contentType()) ? head.contentType() : "application/octet-stream"
            );
        } catch (Exception ex) {
            return new HeadResult(false, null, null);
        }
    }

    @Override
    public byte[] readRangeBuffer(String storageKey, long start, long end) throws IOException {
        if (!isS3Configured()) {
            Path filePath = getFilePath(storageKey);
            int len = (int) Math.max(1, end - start + 1);
            byte[] buf = new byte[len];
            try (RandomAccessFile raf = new RandomAccessFile(filePath.toFile(), "r")) {
                raf.seek(start);
                int read = raf.read(buf, 0, len);
                if (read <= 0) return new byte[0];
                if (read == len) return buf;
                byte[] trimmed = new byte[read];
                System.arraycopy(buf, 0, trimmed, 0, read);
                return trimmed;
            }
        }

        ResponseBytes<GetObjectResponse> bytes = getS3Client().getObjectAsBytes(
            GetObjectRequest.builder()
                .bucket(appProperties.getS3().getBucket())
                .key(storageKey)
                .range("bytes=" + start + "-" + end)
                .build()
        );
        return bytes.asByteArray();
    }

    @Override
    public String createPresignedUploadUrl(String storageKey, String contentType, int expiresInSeconds) {
        getFilePath(storageKey);
        S3Presigner presigner = getS3Presigner();
        if (presigner == null) {
            throw new BadRequestException("S3/B2 storage is not configured");
        }
        PutObjectRequest putReq = PutObjectRequest.builder()
            .bucket(appProperties.getS3().getBucket())
            .key(storageKey)
            .contentType(StringUtils.hasText(contentType) ? contentType : "application/octet-stream")
            .build();
        PutObjectPresignRequest presignReq = PutObjectPresignRequest.builder()
            .signatureDuration(Duration.ofSeconds(Math.max(60, expiresInSeconds)))
            .putObjectRequest(putReq)
            .build();
        return presigner.presignPutObject(presignReq).url().toString();
    }

    @Override
    public String createPresignedDownloadUrl(
        String storageKey,
        String originalName,
        String disposition,
        String mimeType,
        int expiresInSeconds
    ) {
        getFilePath(storageKey);
        S3Presigner presigner = getS3Presigner();
        if (presigner == null) {
            throw new BadRequestException("S3/B2 storage is not configured");
        }
        String safeName = URLEncoder.encode(StringUtils.hasText(originalName) ? originalName : "file", StandardCharsets.UTF_8)
            .replace("+", "%20");
        GetObjectRequest getReq = GetObjectRequest.builder()
            .bucket(appProperties.getS3().getBucket())
            .key(storageKey)
            .responseContentDisposition((StringUtils.hasText(disposition) ? disposition : "attachment") + "; filename=\"" + safeName + "\"")
            .responseContentType(StringUtils.hasText(mimeType) ? mimeType : "application/octet-stream")
            .build();
        GetObjectPresignRequest presignReq = GetObjectPresignRequest.builder()
            .signatureDuration(Duration.ofSeconds(Math.max(60, expiresInSeconds)))
            .getObjectRequest(getReq)
            .build();
        return presigner.presignGetObject(presignReq).url().toString();
    }

    @Override
    public ResolvedDownload resolveDownloadOrStream(
        String storageKey,
        String originalName,
        String disposition,
        String mimeType,
        String missingMessage
    ) {
        String msg = StringUtils.hasText(missingMessage) ? missingMessage : "File is missing from storage";
        if (isS3Configured()) {
            if (!objectExists(storageKey)) {
                throw new ResourceNotFoundException(msg);
            }
            String url = createPresignedDownloadUrl(storageKey, originalName, disposition, mimeType, 300);
            return new ResolvedDownload(url, null, null);
        }

        if (!fileExists(storageKey)) {
            throw new ResourceNotFoundException(msg);
        }
        Path filePath = getFilePath(storageKey);
        Long size = null;
        try {
            size = Files.size(filePath);
        } catch (IOException ignored) {
        }
        return new ResolvedDownload(null, loadAsResource(storageKey), size);
    }

    @Override
    public boolean deleteFile(String storageKey) {
        if (!StringUtils.hasText(storageKey)) return false;
        try {
            if (isS3Configured()) {
                getS3Client().deleteObject(
                    DeleteObjectRequest.builder()
                        .bucket(appProperties.getS3().getBucket())
                        .key(storageKey)
                        .build()
                );
            }
            Path path = getFilePath(storageKey);
            if (Files.exists(path)) {
                Files.delete(path);
            }
            return true;
        } catch (Exception e) {
            log.error("Failed to delete file at storage key {}: {}", storageKey, e.getMessage());
            return false;
        }
    }

    @Override
    public Resource loadAsResource(String storageKey) {
        if (isS3Configured()) {
            try {
                InputStream stream = getS3Client().getObject(
                    GetObjectRequest.builder()
                        .bucket(appProperties.getS3().getBucket())
                        .key(storageKey)
                        .build()
                );
                return new InputStreamResource(stream);
            } catch (Exception ex) {
                throw new ResourceNotFoundException("Asset file is missing from storage");
            }
        }
        try {
            Path filePath = getFilePath(storageKey);
            Resource resource = new UrlResource(filePath.toUri());
            if (resource.exists() && resource.isReadable()) {
                return resource;
            }
            throw new ResourceNotFoundException("Asset file is missing from storage");
        } catch (MalformedURLException e) {
            throw new ResourceNotFoundException("Asset file could not be read");
        }
    }
}
