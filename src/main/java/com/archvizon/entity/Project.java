package com.archvizon.entity;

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
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
@Document(collection = "projects")
public class Project {

    @Id
    private String id;

    @Indexed(unique = true)
    private String projectCode;

    private String name;

    @Builder.Default
    private String description = "";

    @Builder.Default
    private String propertyType = "RESIDENTIAL";

    @Builder.Default
    private Location location = new Location();

    @Indexed
    @Field(targetType = FieldType.OBJECT_ID)
    private String ownerId;

    @Indexed
    @Field(targetType = FieldType.OBJECT_ID)
    private String organizationId;

    @Indexed
    @Field(targetType = FieldType.OBJECT_ID)
    private String workspaceId;

    @Builder.Default
    @Indexed
    @Field(targetType = FieldType.OBJECT_ID)
    private List<String> invitedClientIds = new ArrayList<>();

    @Builder.Default
    private Agreement agreement = new Agreement();

    @Builder.Default
    @Indexed
    private String status = "DRAFT";

    private Instant deadline;

    @Builder.Default
    private String thumbnailUrl = "";

    @Indexed(unique = true, sparse = true)
    private String reviewToken;

    @Builder.Default
    private Boolean reviewLinkEnabled = false;

    private Instant reviewTokenCreatedAt;

    @Builder.Default
    private ClarificationRequest clarificationRequest = new ClarificationRequest();

    @Builder.Default
    private Map<String, Object> metadata = new HashMap<>();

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

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class Location {
        @Builder.Default
        private String address = "";
        @Builder.Default
        private String city = "";
        @Builder.Default
        private String country = "";
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Agreement {
        @Builder.Default
        private Double budget = 0.0;
        @Builder.Default
        private String currency = "INR";
        @Builder.Default
        private String agreedDeliverablesSummary = "";
        @Builder.Default
        private Integer includedRevisionRounds = 2;
        @Builder.Default
        private Double extraCameraAnglePrice = 0.0;
        @Builder.Default
        private String majorChangePolicy = "";
        @Builder.Default
        private List<String> scopeRules = new ArrayList<>();
        @Builder.Default
        private String clientName = "";
        private Instant agreedAt;
        private Instant lockedAt;
        @Field(targetType = FieldType.OBJECT_ID)
        private String lockedBy;
        @Builder.Default
        private String lockedByName = "";
        @Builder.Default
        private Boolean clientAccepted = false;
        private Instant clientAcceptedAt;
        @Builder.Default
        private String clientAcceptedByName = "";
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class ClarificationRequest {
        @Builder.Default
        private String message = "";
        @Field(targetType = FieldType.OBJECT_ID)
        private String requestedBy;
        private Instant requestedAt;
        @Builder.Default
        private String response = "";
        private Instant resolvedAt;
        @Builder.Default
        private Boolean resolved = false;
    }
}
