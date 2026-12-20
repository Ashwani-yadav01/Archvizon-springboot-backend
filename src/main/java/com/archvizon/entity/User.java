package com.archvizon.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;
import org.springframework.data.mongodb.core.mapping.FieldType;

import java.time.Instant;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
@Document(collection = "users")
public class User {

    @Id
    private String id;

    private String name;

    @Indexed(unique = true)
    private String email;

    @JsonIgnore
    private String passwordHash;

    @Builder.Default
    private String role = "FIRM_OWNER";

    @Builder.Default
    private String accountType = "FIRM";

    @Builder.Default
    private Boolean isEmailVerified = true;

    @JsonIgnore
    private String emailVerificationToken;

    @JsonIgnore
    private Instant emailVerificationExpires;

    @Builder.Default
    private String organization = "";

    @Indexed
    @Field(targetType = FieldType.OBJECT_ID)
    private String organizationId;

    @Indexed
    @Field(targetType = FieldType.OBJECT_ID)
    private String workspaceId;

    @Builder.Default
    private String phone = "";

    @Builder.Default
    private String accountStatus = "ACTIVE";

    @JsonIgnore
    private String resetPasswordToken;

    @JsonIgnore
    private Instant resetPasswordExpires;

    private Instant lastLoginAt;

    @CreatedDate
    private Instant createdAt;

    @LastModifiedDate
    private Instant updatedAt;

    @JsonProperty("_id")
    public String getUnderlyingId() {
        return this.id;
    }

    @JsonProperty("_id")
    public void setUnderlyingId(String id) {
        this.id = id;
    }
}
