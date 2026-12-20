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
public class RespondRevisionRequest {

    @NotBlank(message = "Response message is required")
    private String responseMessage;

    @Builder.Default
    private String status = "RESOLVED";
}
