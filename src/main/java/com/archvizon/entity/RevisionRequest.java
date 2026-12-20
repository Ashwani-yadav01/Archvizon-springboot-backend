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

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
@Document(collection = "revisionrequests")
public class RevisionRequest {

    @Id
    private String id;

    @Indexed
    @Field(targetType = FieldType.OBJECT_ID)
    private String deliverableId;

    @Indexed
    @Field(targetType = FieldType.OBJECT_ID)
    private String projectId;

    @Indexed
    @Field(targetType = FieldType.OBJECT_ID)
    private String workspaceId;

    @Indexed
    @Field(targetType = FieldType.OBJECT_ID)
    private String requestedBy;

    @Builder.Default
    private String requestedByName = "";

    @Builder.Default
    private String requestedByEmail = "";

    @Field(targetType = FieldType.OBJECT_ID)
    private String attachmentAssetId;

    @Builder.Default
    private String attachmentName = "";

    private String description;

    @Builder.Default
    private Pin pin = new Pin();

    private Integer pinNumber;

    @Builder.Default
    @Indexed
    private String assessment = "PENDING";

    @Builder.Default
    private Double additionalCost = 0.0;

    @Builder.Default
    private Integer deadlineImpactDays = 0;

    @Field(targetType = FieldType.OBJECT_ID)
    private String assessedBy;

    private Instant assessedAt;

    @Builder.Default
    private String assessmentReason = "";

    @Builder.Default
    private Boolean exceededIncludedRounds = false;

    @Field(targetType = FieldType.OBJECT_ID)
    private String changeOrderId;

    @Builder.Default
    private String status = "OPEN";

    @Builder.Default
    private ResponseDetails response = new ResponseDetails();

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
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Pin {
        private Double x;
        private Double y;
        @Builder.Default
        private String locationLabel = "";
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class ResponseDetails {
        @Builder.Default
        private String message = "";
        @Field(targetType = FieldType.OBJECT_ID)
        private String respondedBy;
        private Instant respondedAt;
    }
}
