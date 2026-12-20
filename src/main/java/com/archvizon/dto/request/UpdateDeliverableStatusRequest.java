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
public class UpdateDeliverableStatusRequest {

    @NotBlank(message = "Review status is required")
    private String reviewStatus;

    private String notes;
}
