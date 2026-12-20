package com.archvizon.util;

import com.archvizon.exception.BadRequestException;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

public final class FileValidationUtil {
    private FileValidationUtil() {}

    public static final List<String> ALLOWED_EXTENSIONS = List.of(
        ".jpg", ".jpeg", ".png", ".webp", ".bmp", ".tiff",
        ".pdf", ".dwg", ".dxf", ".rvt", ".ifc", ".skp", ".pln",
        ".obj", ".fbx", ".blend", ".3ds", ".max", ".dae", ".gltf", ".glb",
        ".zip", ".rar", ".7z",
        ".mp4", ".mov", ".avi", ".mkv"
    );

    public static final Map<String, List<String>> EXTENSION_MIME_ALLOWLIST = Map.ofEntries(
        Map.entry(".jpg", List.of("image/jpeg", "image/pjpeg")),
        Map.entry(".jpeg", List.of("image/jpeg", "image/pjpeg")),
        Map.entry(".png", List.of("image/png")),
        Map.entry(".webp", List.of("image/webp")),
        Map.entry(".bmp", List.of("image/bmp", "image/x-ms-bmp")),
        Map.entry(".tiff", List.of("image/tiff")),
        Map.entry(".pdf", List.of("application/pdf")),
        Map.entry(".zip", List.of("application/zip", "application/x-zip-compressed", "application/octet-stream")),
        Map.entry(".rar", List.of("application/vnd.rar", "application/x-rar-compressed", "application/octet-stream")),
        Map.entry(".7z", List.of("application/x-7z-compressed", "application/octet-stream")),
        Map.entry(".mp4", List.of("video/mp4", "application/mp4")),
        Map.entry(".mov", List.of("video/quicktime")),
        Map.entry(".avi", List.of("video/x-msvideo", "video/avi")),
        Map.entry(".mkv", List.of("video/x-matroska", "application/octet-stream")),
        Map.entry(".gltf", List.of("model/gltf+json", "application/json", "application/octet-stream")),
        Map.entry(".glb", List.of("model/gltf-binary", "application/octet-stream")),
        Map.entry(".obj", List.of("model/obj", "text/plain", "application/octet-stream")),
        Map.entry(".fbx", List.of("application/octet-stream")),
        Map.entry(".blend", List.of("application/octet-stream")),
        Map.entry(".dae", List.of("model/vnd.collada+xml", "application/xml", "text/xml", "application/octet-stream")),
        Map.entry(".dwg", List.of("application/acad", "image/vnd.dwg", "application/octet-stream")),
        Map.entry(".dxf", List.of("application/dxf", "image/vnd.dxf", "text/plain", "application/octet-stream")),
        Map.entry(".rvt", List.of("application/octet-stream")),
        Map.entry(".ifc", List.of("application/x-step", "text/plain", "application/octet-stream")),
        Map.entry(".skp", List.of("application/octet-stream")),
        Map.entry(".pln", List.of("application/octet-stream")),
        Map.entry(".3ds", List.of("application/x-3ds", "application/octet-stream")),
        Map.entry(".max", List.of("application/octet-stream"))
    );

    public record ValidatedMetadata(String ext, String mimeType, long size) {}

    public static String getExtension(String filename) {
        if (filename == null) return "";
        int dot = filename.lastIndexOf('.');
        return dot >= 0 ? filename.substring(dot).toLowerCase() : "";
    }

    public static String getBaseName(String filename) {
        if (filename == null || filename.isBlank()) return "file";
        int slash = Math.max(filename.lastIndexOf('/'), filename.lastIndexOf('\\'));
        String nameOnly = slash >= 0 ? filename.substring(slash + 1) : filename;
        int dot = nameOnly.lastIndexOf('.');
        return dot > 0 ? nameOnly.substring(0, dot) : nameOnly;
    }

    public static ValidatedMetadata validateUploadMetadata(String originalName, String mimeType, Long size, int maxUploadSizeMb) {
        String ext = getExtension(originalName);
        if (!ALLOWED_EXTENSIONS.contains(ext)) {
            throw new BadRequestException("File format " + (ext.isEmpty() ? "(unknown)" : ext) + " is not supported.");
        }

        String mime = mimeType != null ? mimeType.trim().toLowerCase() : "";
        List<String> allowedMimes = EXTENSION_MIME_ALLOWLIST.get(ext);
        if (allowedMimes != null && !mime.isEmpty() && !allowedMimes.contains(mime)) {
            throw new BadRequestException("Uploaded file MIME type '" + mime + "' does not match extension '" + ext + "'");
        }

        long numericSize = size != null ? size : 0L;
        long maxBytes = (long) Math.max(1, maxUploadSizeMb) * 1024L * 1024L;
        if (numericSize <= 0 || numericSize > maxBytes) {
            throw new BadRequestException("File size must be between 1 byte and " + maxUploadSizeMb + " MB");
        }

        String resolvedMime = !mime.isEmpty()
            ? mime
            : (allowedMimes != null && !allowedMimes.isEmpty() ? allowedMimes.get(0) : "application/octet-stream");
        return new ValidatedMetadata(ext, resolvedMime, numericSize);
    }

    public static void validateMultipartFile(MultipartFile file, int maxUploadSizeMb) throws IOException {
        if (file == null || file.isEmpty()) {
            throw new BadRequestException("Uploaded file is empty");
        }
        String originalName = file.getOriginalFilename() != null ? file.getOriginalFilename() : "file";
        ValidatedMetadata meta = validateUploadMetadata(originalName, file.getContentType(), file.getSize(), maxUploadSizeMb);

        byte[] header = new byte[64];
        int bytesRead;
        try (InputStream is = file.getInputStream()) {
            bytesRead = is.read(header);
        }
        if (bytesRead <= 0) {
            throw new BadRequestException("Uploaded file is empty");
        }
        byte[] actualHeader = new byte[bytesRead];
        System.arraycopy(header, 0, actualHeader, 0, bytesRead);
        validateFileHeaderBuffer(actualHeader, meta.ext());
    }

    public static void validateFileHeaderBuffer(byte[] headerBuf, String ext) {
        if (headerBuf == null || headerBuf.length == 0) {
            throw new BadRequestException("Uploaded file is empty");
        }
        if (detectSuspiciousPayload(headerBuf)) {
            throw new BadRequestException("Uploaded file failed security inspection (executable or active script content is not allowed)");
        }
        if (!verifyMagicBytes(ext, headerBuf)) {
            throw new BadRequestException("File contents do not match the declared '" + ext + "' format");
        }
    }

    public static boolean detectSuspiciousPayload(byte[] headerBuf) {
        if (headerBuf == null || headerBuf.length == 0) return false;
        if (hasPrefix(headerBuf, 0, 0x4d, 0x5a)
            || hasPrefix(headerBuf, 0, 0x7f, 0x45, 0x4c, 0x46)
            || hasAscii(headerBuf, 0, "#!")) {
            return true;
        }
        String headText = new String(headerBuf, StandardCharsets.UTF_8).trim().toLowerCase();
        return headText.startsWith("<!doctype html")
            || headText.startsWith("<html")
            || headText.startsWith("<script")
            || headText.contains("<script");
    }

    public static boolean verifyMagicBytes(String ext, byte[] buf) {
        if (ext == null) return true;
        return switch (ext) {
            case ".jpg", ".jpeg" -> hasPrefix(buf, 0, 0xff, 0xd8, 0xff);
            case ".png" -> hasPrefix(buf, 0, 0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a);
            case ".webp" -> hasAscii(buf, 0, "RIFF") && hasAscii(buf, 8, "WEBP");
            case ".bmp" -> hasAscii(buf, 0, "BM");
            case ".tiff" -> hasPrefix(buf, 0, 0x49, 0x49, 0x2a, 0x00) || hasPrefix(buf, 0, 0x4d, 0x4d, 0x00, 0x2a);
            case ".pdf" -> hasAscii(buf, 0, "%PDF-");
            case ".zip" -> hasPrefix(buf, 0, 0x50, 0x4b, 0x03, 0x04)
                || hasPrefix(buf, 0, 0x50, 0x4b, 0x05, 0x06)
                || hasPrefix(buf, 0, 0x50, 0x4b, 0x07, 0x08);
            case ".rar" -> hasPrefix(buf, 0, 0x52, 0x61, 0x72, 0x21);
            case ".7z" -> hasPrefix(buf, 0, 0x37, 0x7a, 0xbc, 0xaf, 0x27, 0x1c);
            case ".glb" -> hasAscii(buf, 0, "glTF");
            case ".mp4", ".mov" -> hasAscii(buf, 4, "ftyp")
                || hasAscii(buf, 4, "moov")
                || hasAscii(buf, 4, "mdat")
                || hasAscii(buf, 4, "wide")
                || hasAscii(buf, 4, "free");
            case ".avi" -> hasAscii(buf, 0, "RIFF") && hasAscii(buf, 8, "AVI ");
            case ".mkv" -> hasPrefix(buf, 0, 0x1a, 0x45, 0xdf, 0xa3);
            default -> true;
        };
    }

    public static String sanitizeSvgContent(String svgText) {
        if (svgText == null) return "";
        return svgText
            .replaceAll("(?is)<script[\\s\\S]*?>[\\s\\S]*?</script>", "")
            .replaceAll("(?is)<foreignObject[\\s\\S]*?>[\\s\\S]*?</foreignObject>", "")
            .replaceAll("(?is)<(iframe|object|embed|applet)[\\s\\S]*?>[\\s\\S]*?</\\1>", "")
            .replaceAll("(?is)<(iframe|object|embed|applet)[^>]*?/?>", "")
            .replaceAll("(?i)\\son[a-z]+\\s*=\\s*(\"[^\"]*\"|'[^']*'|[^\\s>]+)", "")
            .replaceAll("(?i)(href|xlink:href)\\s*=\\s*(\"\\s*javascript:[^\"]*\"|'\\s*javascript:[^']*')", "$1=\"#\"");
    }

    private static boolean hasPrefix(byte[] buf, int offset, int... bytes) {
        if (buf == null || buf.length < offset + bytes.length) return false;
        for (int i = 0; i < bytes.length; i++) {
            if ((buf[offset + i] & 0xFF) != bytes[i]) return false;
        }
        return true;
    }

    private static boolean hasAscii(byte[] buf, int offset, String text) {
        if (buf == null || buf.length < offset + text.length()) return false;
        String slice = new String(buf, offset, text.length(), StandardCharsets.US_ASCII);
        return text.equals(slice);
    }
}
