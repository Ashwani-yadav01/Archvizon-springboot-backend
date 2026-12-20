package com.archvizon.exception;

import com.archvizon.dto.response.ValidationErrorItem;

import java.util.List;

public class ConflictException extends AppException {
    public ConflictException(String message) {
        super(409, message);
    }

    public ConflictException(String message, List<ValidationErrorItem> errors) {
        super(409, message, errors);
    }
}
