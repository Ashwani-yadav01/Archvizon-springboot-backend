package com.archvizon.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ErrorResponse {

    @Builder.Default
    private boolean success = false;

    private String message;

    @Builder.Default
    private List<ValidationErrorItem> errors = new ArrayList<>();

    public static ErrorResponse of(String message) {
        return ErrorResponse.builder()
            .success(false)
            .message(message)
            .errors(new ArrayList<>())
            .build();
    }

    public static ErrorResponse of(String message, List<ValidationErrorItem> errors) {
        return ErrorResponse.builder()
            .success(false)
            .message(message)
            .errors(errors != null ? errors : new ArrayList<>())
            .build();
    }
}
