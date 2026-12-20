package com.archvizon.dto.request;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AssessRevisionRequest {
    private String assessment;
    private Double additionalCost;
    private Integer deadlineImpactDays;
    private String assessmentReason;
}
