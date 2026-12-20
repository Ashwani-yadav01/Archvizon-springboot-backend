package com.archvizon.exception;

public class NotImplementedException extends AppException {
    public NotImplementedException(String message) {
        super(501, message);
    }
}
