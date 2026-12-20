package com.archvizon.util;

import com.archvizon.dto.response.ApiResponse;
import com.archvizon.service.interfaces.StorageService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;

public final class StreamResponseHelper {

    private StreamResponseHelper() {}

    public static ResponseEntity<?> buildDownloadOrStreamResponse(
        StorageService.ResolvedDownload resolved,
        String mimeType,
        String disposition,
        String originalName,
        Long fallbackSize,
        String cacheControl,
        String format
    ) {
        if (resolved.presignedUrl() != null && !resolved.presignedUrl().isBlank()) {
            if ("json".equalsIgnoreCase(format)) {
                return ResponseEntity.ok(ApiResponse.success(
                    "Presigned URL generated",
                    Map.of(
                        "url", resolved.presignedUrl(),
                        "originalName", originalName != null ? originalName : "file"
                    )
                ));
            }
            return ResponseEntity.status(HttpStatus.FOUND)
                .location(URI.create(resolved.presignedUrl()))
                .build();
        }

        String safeName = (originalName != null && !originalName.isBlank()) ? originalName : "file";
        String encodedName = URLEncoder.encode(safeName, StandardCharsets.UTF_8).replace("+", "%20");
        String safeMime = (mimeType != null && !mimeType.isBlank()) ? mimeType : MediaType.APPLICATION_OCTET_STREAM_VALUE;

        ResponseEntity.BodyBuilder builder = ResponseEntity.ok()
            .contentType(MediaType.parseMediaType(safeMime))
            .header(HttpHeaders.CONTENT_DISPOSITION, disposition + "; filename=\"" + encodedName + "\"");

        Long size = resolved.size() != null ? resolved.size() : fallbackSize;
        if (size != null && size >= 0) {
            builder.contentLength(size);
        }
        if (cacheControl != null && !cacheControl.isBlank()) {
            builder.header(HttpHeaders.CACHE_CONTROL, cacheControl);
        }

        return builder.body(resolved.resource());
    }
}
