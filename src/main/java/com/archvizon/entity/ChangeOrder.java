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
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
@Document(collection = "changeorders")
public class ChangeOrder {

    @Id
    private String id;

    @Indexed
    @Field(targetType = FieldType.OBJECT_ID)
    private String workspaceId;

    @Indexed
    @Field(targetType = FieldType.OBJECT_ID)
    private String projectId;

    @Builder.Default
    @Field(targetType = FieldType.OBJECT_ID)
    private List<String> revisionRequestIds = new ArrayList<>();

    private String title;

    @Builder.Default
    private String reason = "";

    @Builder.Default
    private String currency = "INR";

    @Builder.Default
    private Double originalProjectPrice = 0.0;

    @Builder.Default
    private Double additionalAmount = 0.0;

    @Builder.Default
    private Double revisedProjectPrice = 0.0;

    @Builder.Default
    private Integer deadlineImpactDays = 0;

    @Builder.Default
    @Indexed
    private String status = "AWAITING_APPROVAL";

    @Builder.Default
    @Indexed
    private String paymentStatus = "UNPAID";

    private Instant paidAt;

    @Builder.Default
    private String paymentMethod = "";

    @Builder.Default
    private String paymentReference = "";

    @Builder.Default
    private String invoiceNumber = "";

    @Builder.Default
    private String stripeSessionId = "";

    @Field(targetType = FieldType.OBJECT_ID)
    private String createdBy;

    @Field(targetType = FieldType.OBJECT_ID)
    private String respondedBy;

    @Builder.Default
    private String respondedByName = "";

    private Instant respondedAt;

    @Builder.Default
    private String responseNotes = "";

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
