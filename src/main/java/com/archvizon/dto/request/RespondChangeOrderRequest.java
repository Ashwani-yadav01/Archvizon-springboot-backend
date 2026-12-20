package com.archvizon.dto.request;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RespondChangeOrderRequest {
    private String decision;
    private String responseNotes;
    private String respondedByName;
    private String clientName;
}
