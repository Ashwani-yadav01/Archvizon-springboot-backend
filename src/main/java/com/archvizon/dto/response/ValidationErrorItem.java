package com.archvizon.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class ValidationErrorItem {

    private String field;
    private String message;
    private Object value;

    public ValidationErrorItem(String field, String message) {
        this.field = field;
        this.message = message;
    }
}
