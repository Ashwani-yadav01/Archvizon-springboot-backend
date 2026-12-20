package com.archvizon.dto.request;

import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RequestRevisionRequest {

    @NotBlank(message = "Revision description explaining required changes is required")
    private String description;

    private Object pin;
}
