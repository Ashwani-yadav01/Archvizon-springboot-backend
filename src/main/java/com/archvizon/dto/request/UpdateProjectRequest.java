package com.archvizon.dto.request;

import com.archvizon.entity.Project;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UpdateProjectRequest {

    @Size(min = 2, max = 150, message = "Project name must be between 2 and 150 characters")
    private String name;

    private String description;

    @Pattern(
        regexp = "^(RESIDENTIAL|COMMERCIAL|MIXED_USE|HOSPITALITY|INDUSTRIAL|OTHER)$",
        message = "Invalid property type"
    )
    private String propertyType;

    private Project.Location location;
    private String status;
    private Instant deadline;
    private String thumbnailUrl;
    private Map<String, Object> metadata;
    private Map<String, Object> agreement;
}
