package com.archvizon.exception;

import com.archvizon.dto.response.ValidationErrorItem;

import java.util.List;

public class BadRequestException extends AppException {
    public BadRequestException(String message) {
        super(400, message);
    }

    public BadRequestException(String message, List<ValidationErrorItem> errors) {
        super(400, message, errors);
    }
}
