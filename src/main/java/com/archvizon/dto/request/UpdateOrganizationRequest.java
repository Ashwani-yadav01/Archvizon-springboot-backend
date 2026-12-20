package com.archvizon.dto.request;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UpdateOrganizationRequest {
    private String name;
    private String organizationType;
    private String contactEmail;
    private String phone;
    private Map<String, Object> address;
    private Map<String, Object> settings;
}
