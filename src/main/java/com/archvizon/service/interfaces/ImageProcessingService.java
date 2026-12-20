package com.archvizon.service.interfaces;

import com.archvizon.entity.Asset;

public interface ImageProcessingService {

    record ImageBufferResult(byte[] buffer, String mimeType, String ext) {}

    record VariantsResult(
        String thumbnailStorageKey,
        String thumbnailMimeType,
        String watermarkedStorageKey,
        String watermarkedMimeType
    ) {}

    boolean isImageAsset(String mimeType, String originalName);

    boolean isSvgAsset(String mimeType, String originalName);

    boolean isRasterAsset(String mimeType, String originalName);

    ImageBufferResult generateThumbnailBuffer(byte[] inputBuffer, String mimeType, String originalName, int width, int height);

    ImageBufferResult generateWatermarkedBuffer(byte[] inputBuffer, String mimeType, String originalName, String watermarkText);

    VariantsResult processAndSaveVariants(byte[] inputBuffer, String storageKey, String mimeType, String originalName, String projectCode);

    VariantsResult ensureVariantsForAsset(Asset asset, String projectCode);
}
