package com.archvizon.dto.request;

import com.archvizon.entity.ServiceRequest;
import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AddServiceRequestDto {

    @NotBlank(message = "Service type is required")
    private String serviceType;

    private ServiceRequest.Requirements requirements;
    private ServiceRequest.StylePreferences stylePreferences;
    private ServiceRequest.OutputSpecifications outputSpecifications;
}
