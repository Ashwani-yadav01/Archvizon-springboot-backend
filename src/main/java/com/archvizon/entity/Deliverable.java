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
import java.util.HashMap;
import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
@Document(collection = "deliverables")
public class Deliverable {

    @Id
    private String id;

    @Indexed
    @Field(targetType = FieldType.OBJECT_ID)
    private String projectId;

    @Indexed
    @Field(targetType = FieldType.OBJECT_ID)
    private String workspaceId;

    @Field(targetType = FieldType.OBJECT_ID)
    private String serviceRequestId;

    @Indexed
    @Field(targetType = FieldType.OBJECT_ID)
    private String assetId;

    private String deliverableType;

    @Builder.Default
    private Integer version = 1;

    @Indexed
    @Field(targetType = FieldType.OBJECT_ID)
    private String parentDeliverableId;

    @Builder.Default
    private String title = "";

    @Builder.Default
    private String notes = "";

    @Builder.Default
    private String hostedTourUrl = "";

    @Field(targetType = FieldType.OBJECT_ID)
    private String originalAssetId;

    @Builder.Default
    private Map<String, Object> metadata = new HashMap<>();

    @Indexed
    @Field(targetType = FieldType.OBJECT_ID)
    private String uploadedBy;

    @Builder.Default
    @Indexed
    private String reviewStatus = "PENDING_INTERNAL_REVIEW";

    @Field(targetType = FieldType.OBJECT_ID)
    private String approvedBy;

    @Builder.Default
    private String approvedByName = "";

    private Instant approvedAt;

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
