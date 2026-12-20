package com.archvizon.service.impl;

import com.archvizon.entity.Asset;
import com.archvizon.repository.AssetRepository;
import com.archvizon.service.interfaces.ImageProcessingService;
import com.archvizon.service.interfaces.StorageService;
import com.archvizon.util.FileValidationUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Set;

@Slf4j
@Service
@RequiredArgsConstructor
public class ImageProcessingServiceImpl implements ImageProcessingService {

    private static final Set<String> RASTER_EXTENSIONS = Set.of(".jpg", ".jpeg", ".png", ".webp");
    private static final Set<String> SUPPORTED_EXTENSIONS = Set.of(".jpg", ".jpeg", ".png", ".webp", ".svg");
    private static final Set<String> SUPPORTED_MIMES = Set.of("image/jpeg", "image/png", "image/webp", "image/svg+xml");

    private final StorageService storageService;
    private final AssetRepository assetRepository;

    @Override
    public boolean isImageAsset(String mimeType, String originalName) {
        String ext = FileValidationUtil.getExtension(originalName);
        String mime = mimeType != null ? mimeType.toLowerCase() : "";
        return SUPPORTED_MIMES.contains(mime) || SUPPORTED_EXTENSIONS.contains(ext);
    }

    @Override
    public boolean isSvgAsset(String mimeType, String originalName) {
        String ext = FileValidationUtil.getExtension(originalName);
        String mime = mimeType != null ? mimeType.toLowerCase() : "";
        return "image/svg+xml".equals(mime) || ".svg".equals(ext);
    }

    @Override
    public boolean isRasterAsset(String mimeType, String originalName) {
        String ext = FileValidationUtil.getExtension(originalName);
        String mime = mimeType != null ? mimeType.toLowerCase() : "";
        return Set.of("image/jpeg", "image/png", "image/webp").contains(mime) || RASTER_EXTENSIONS.contains(ext);
    }

    @Override
    public ImageBufferResult generateThumbnailBuffer(byte[] inputBuffer, String mimeType, String originalName, int width, int height) {
        if (!isImageAsset(mimeType, originalName) || inputBuffer == null || inputBuffer.length == 0 || isSvgAsset(mimeType, originalName)) {
            return null;
        }
        try {
            BufferedImage src = ImageIO.read(new ByteArrayInputStream(inputBuffer));
            if (src == null) return null;

            double scale = Math.max((double) width / src.getWidth(), (double) height / src.getHeight());
            int scaledW = Math.max(1, (int) Math.round(src.getWidth() * scale));
            int scaledH = Math.max(1, (int) Math.round(src.getHeight() * scale));

            BufferedImage scaled = new BufferedImage(scaledW, scaledH, BufferedImage.TYPE_INT_RGB);
            Graphics2D gScaled = scaled.createGraphics();
            gScaled.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            gScaled.setColor(Color.WHITE);
            gScaled.fillRect(0, 0, scaledW, scaledH);
            gScaled.drawImage(src, 0, 0, scaledW, scaledH, null);
            gScaled.dispose();

            int cropX = Math.max(0, (scaledW - width) / 2);
            int cropY = Math.max(0, (scaledH - height) / 2);
            int cropW = Math.min(width, scaledW - cropX);
            int cropH = Math.min(height, scaledH - cropY);
            BufferedImage thumb = scaled.getSubimage(cropX, cropY, cropW, cropH);

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            ImageIO.write(thumb, "jpg", out);
            return new ImageBufferResult(out.toByteArray(), "image/jpeg", "jpg");
        } catch (Exception ex) {
            log.debug("Thumbnail generation failed: {}", ex.getMessage());
            return null;
        }
    }

    @Override
    public ImageBufferResult generateWatermarkedBuffer(byte[] inputBuffer, String mimeType, String originalName, String watermarkText) {
        if (!isImageAsset(mimeType, originalName) || inputBuffer == null || inputBuffer.length == 0) {
            return null;
        }
        String label = StringUtils.hasText(watermarkText) ? watermarkText : "ARCHVIZON • PREVIEW ONLY";

        if (isSvgAsset(mimeType, originalName)) {
            byte[] injected = injectSvgWatermark(inputBuffer, label);
            return new ImageBufferResult(injected, "image/svg+xml", "svg");
        }

        try {
            BufferedImage src = ImageIO.read(new ByteArrayInputStream(inputBuffer));
            if (src == null) return null;

            double scale = Math.min(1.0, Math.min(1600.0 / src.getWidth(), 1600.0 / src.getHeight()));
            int outW = Math.max(1, (int) Math.round(src.getWidth() * scale));
            int outH = Math.max(1, (int) Math.round(src.getHeight() * scale));

            BufferedImage canvas = new BufferedImage(outW, outH, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = canvas.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, outW, outH);
            g.drawImage(src, 0, 0, outW, outH, null);

            int fontSize = Math.max(16, (int) Math.round(Math.min(outW, outH) * 0.032));
            int stepX = Math.max(260, fontSize * 12);
            int stepY = Math.max(160, (int) Math.round(fontSize * 6.5));
            Font font = new Font(Font.SANS_SERIF, Font.BOLD, fontSize);
            g.setFont(font);

            AffineTransform originalTransform = g.getTransform();
            g.rotate(Math.toRadians(-28), outW / 2.0, outH / 2.0);
            for (int y = -outH; y < outH * 2; y += stepY) {
                for (int x = -outW; x < outW * 2; x += stepX) {
                    g.setColor(new Color(15, 23, 42, 72));
                    g.drawString(label, x + 2, y + 2);
                    g.setColor(new Color(255, 255, 255, 88));
                    g.drawString(label, x, y);
                }
            }
            g.setTransform(originalTransform);
            g.dispose();

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            ImageIO.write(canvas, "jpg", out);
            return new ImageBufferResult(out.toByteArray(), "image/jpeg", "jpg");
        } catch (Exception ex) {
            log.debug("Watermarked preview generation failed: {}", ex.getMessage());
            return null;
        }
    }

    @Override
    public VariantsResult processAndSaveVariants(byte[] inputBuffer, String storageKey, String mimeType, String originalName, String projectCode) {
        if (!isImageAsset(mimeType, originalName) || inputBuffer == null || inputBuffer.length == 0) {
            return new VariantsResult(null, null, null, null);
        }

        String label = StringUtils.hasText(projectCode)
            ? "ARCHVIZON • " + projectCode + " PREVIEW"
            : "ARCHVIZON • PREVIEW ONLY";

        ImageBufferResult thumb = generateThumbnailBuffer(inputBuffer, mimeType, originalName, 480, 320);
        ImageBufferResult wm = generateWatermarkedBuffer(inputBuffer, mimeType, originalName, label);

        String normalized = (storageKey != null ? storageKey : "").replace('\\', '/').replaceAll("^/+", "");
        int lastSlash = normalized.lastIndexOf('/');
        String dir = lastSlash >= 0 ? normalized.substring(0, lastSlash) + "/variants" : "variants";
        String fileBase = FileValidationUtil.getBaseName(normalized);
        String wmExt = wm != null ? wm.ext() : "jpg";

        String thumbKey = null;
        String thumbMime = null;
        String wmKey = null;
        String wmMime = null;

        try {
            if (thumb != null) {
                thumbKey = dir + "/" + fileBase + "_thumb." + thumb.ext();
                storageService.saveBuffer(thumbKey, thumb.buffer(), thumb.mimeType());
                thumbMime = thumb.mimeType();
            }
            if (wm != null) {
                wmKey = dir + "/" + fileBase + "_wm." + wmExt;
                storageService.saveBuffer(wmKey, wm.buffer(), wm.mimeType());
                wmMime = wm.mimeType();
            }
        } catch (Exception ex) {
            log.warn("Failed to persist image variants for {}: {}", storageKey, ex.getMessage());
        }

        return new VariantsResult(thumbKey, thumbMime, wmKey, wmMime);
    }

    @Override
    public VariantsResult ensureVariantsForAsset(Asset asset, String projectCode) {
        if (asset == null || !StringUtils.hasText(asset.getStorageKey())
            || !isImageAsset(asset.getMimeType(), asset.getOriginalName())) {
            return null;
        }

        boolean hasThumb = StringUtils.hasText(asset.getThumbnailStorageKey())
            && storageService.objectExists(asset.getThumbnailStorageKey());
        boolean hasWm = StringUtils.hasText(asset.getWatermarkedStorageKey())
            && storageService.objectExists(asset.getWatermarkedStorageKey());

        if (hasThumb && hasWm) {
            return new VariantsResult(
                asset.getThumbnailStorageKey(),
                StringUtils.hasText(asset.getThumbnailMimeType()) ? asset.getThumbnailMimeType() : "image/jpeg",
                asset.getWatermarkedStorageKey(),
                StringUtils.hasText(asset.getWatermarkedMimeType()) ? asset.getWatermarkedMimeType() : asset.getMimeType()
            );
        }

        try {
            byte[] inputBuffer = storageService.getBuffer(asset.getStorageKey());
            VariantsResult generated = processAndSaveVariants(
                inputBuffer,
                asset.getStorageKey(),
                asset.getMimeType(),
                asset.getOriginalName(),
                projectCode
            );

            if (StringUtils.hasText(asset.getId()) && (generated.thumbnailStorageKey() != null || generated.watermarkedStorageKey() != null)) {
                if (generated.thumbnailStorageKey() != null) {
                    asset.setThumbnailStorageKey(generated.thumbnailStorageKey());
                    asset.setThumbnailMimeType(generated.thumbnailMimeType());
                }
                if (generated.watermarkedStorageKey() != null) {
                    asset.setWatermarkedStorageKey(generated.watermarkedStorageKey());
                    asset.setWatermarkedMimeType(generated.watermarkedMimeType());
                }
                assetRepository.save(asset);
            }

            return generated;
        } catch (Exception ex) {
            log.debug("Failed to lazily generate variants for asset {}: {}", asset.getId(), ex.getMessage());
            return null;
        }
    }

    private byte[] injectSvgWatermark(byte[] svgBuffer, String labelText) {
        String rawSvg = FileValidationUtil.sanitizeSvgContent(new String(svgBuffer, StandardCharsets.UTF_8));
        String safeText = escapeXml(labelText);
        String wmGroup = "\n  <g pointer-events=\"none\" opacity=\"0.34\">\n"
            + "    <defs>\n"
            + "      <pattern id=\"av-wm\" width=\"320\" height=\"180\" patternUnits=\"userSpaceOnUse\" patternTransform=\"rotate(-26)\">\n"
            + "        <text x=\"16\" y=\"96\" font-family=\"Arial, Helvetica, sans-serif\" font-size=\"18\" font-weight=\"700\" letter-spacing=\"2\" fill=\"#0f172a\">" + safeText + "</text>\n"
            + "        <text x=\"14\" y=\"94\" font-family=\"Arial, Helvetica, sans-serif\" font-size=\"18\" font-weight=\"700\" letter-spacing=\"2\" fill=\"#f8fafc\">" + safeText + "</text>\n"
            + "      </pattern>\n"
            + "    </defs>\n"
            + "    <rect width=\"100%\" height=\"100%\" fill=\"url(#av-wm)\" />\n"
            + "  </g>\n</svg>";
        if (rawSvg.toLowerCase().contains("</svg>")) {
            return rawSvg.replaceAll("(?i)</svg>", wmGroup).getBytes(StandardCharsets.UTF_8);
        }
        return svgBuffer;
    }

    private String escapeXml(String text) {
        if (text == null) return "";
        return text
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;");
    }
}
