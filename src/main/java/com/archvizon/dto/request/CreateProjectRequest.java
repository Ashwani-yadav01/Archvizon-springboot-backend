package com.archvizon.dto.request;

import com.archvizon.entity.Project;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.List;
import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CreateProjectRequest {

    @NotBlank(message = "Project name is required")
    @Size(min = 2, max = 150, message = "Project name must be between 2 and 150 characters")
    private String name;

    private String description;

    @Pattern(
        regexp = "^(RESIDENTIAL|COMMERCIAL|MIXED_USE|HOSPITALITY|INDUSTRIAL|OTHER)$",
        message = "Invalid property type"
    )
    private String propertyType;

    private Project.Location location;
    private Instant deadline;
    private List<ServiceItemDto> services;
    private Map<String, Object> metadata;
    private String template;
    private Map<String, Object> agreement;

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class ServiceItemDto {
        private String serviceType;
        private Map<String, Object> requirements;
        private Map<String, Object> stylePreferences;
        private Map<String, Object> outputSpecifications;
    }
}
