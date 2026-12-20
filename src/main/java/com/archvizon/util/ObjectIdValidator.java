package com.archvizon.util;

import com.archvizon.exception.BadRequestException;
import org.bson.types.ObjectId;

public final class ObjectIdValidator {
    private ObjectIdValidator() {}

    public static boolean isValid(String id) {
        return id != null && ObjectId.isValid(id.trim());
    }

    public static String requireValid(String id, String message) {
        if (!isValid(id)) {
            throw new BadRequestException(message);
        }
        return id.trim();
    }

    public static String normalizeNullable(String id) {
        if (id == null || id.isBlank()) {
            return null;
        }
        return id.trim();
    }
}
