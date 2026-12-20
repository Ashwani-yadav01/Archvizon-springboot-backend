package com.archvizon.exception;

public class BadGatewayException extends AppException {
    public BadGatewayException(String message) {
        super(502, message);
    }
}
