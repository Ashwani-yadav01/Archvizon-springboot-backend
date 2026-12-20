package com.archvizon.dto.request;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RegisterFirmRequest {

    @NotBlank(message = "Firm / Studio name is required")
    @Size(min = 2, max = 150, message = "Firm name must be between 2 and 150 characters")
    private String firmName;

    @Pattern(
        regexp = "^(ARCHITECTURAL_FIRM|DEVELOPER|INTERIOR_STUDIO|MARKETING_AGENCY|OTHER)$",
        message = "Invalid organization type"
    )
    private String organizationType;

    @NotBlank(message = "Firm owner / manager name is required")
    @Size(min = 2, max = 100, message = "Name must be between 2 and 100 characters")
    private String name;

    @NotBlank(message = "Firm email address is required")
    @Email(message = "Please provide a valid email address")
    private String email;

    @NotBlank(message = "Password is required")
    @Size(min = 8, message = "Password must be at least 8 characters long")
    private String password;

    private String phone;
    private String city;
    private String country;

    @Pattern(
        regexp = "^(PROJECT_MANAGER|FIRM_OWNER)$",
        message = "Invalid account role; must be PROJECT_MANAGER or FIRM_OWNER"
    )
    private String accountRole;
}
