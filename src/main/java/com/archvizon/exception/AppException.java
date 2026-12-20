package com.archvizon.exception;

import com.archvizon.dto.response.ValidationErrorItem;
import lombok.Getter;

import java.util.ArrayList;
import java.util.List;

@Getter
public class AppException extends RuntimeException {

    private final int statusCode;
    private final List<ValidationErrorItem> errors;

    public AppException(int statusCode, String message) {
        super(message);
        this.statusCode = statusCode;
        this.errors = new ArrayList<>();
    }

    public AppException(int statusCode, String message, List<ValidationErrorItem> errors) {
        super(message);
        this.statusCode = statusCode;
        this.errors = errors != null ? errors : new ArrayList<>();
    }
}
