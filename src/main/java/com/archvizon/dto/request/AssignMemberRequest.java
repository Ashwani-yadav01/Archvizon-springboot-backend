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
public class AssignMemberRequest {

    @NotBlank(message = "Valid assignee user ID is required")
    private String assignedTo;

    private String serviceRequestId;
    private String roleOnProject;
    private String notes;
}
