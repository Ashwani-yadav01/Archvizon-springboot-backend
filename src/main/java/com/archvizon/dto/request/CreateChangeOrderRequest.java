package com.archvizon.dto.request;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CreateChangeOrderRequest {
    private String title;
    private String reason;
    private List<String> revisionRequestIds;
    private Double additionalAmount;
    private Integer deadlineImpactDays;
}
