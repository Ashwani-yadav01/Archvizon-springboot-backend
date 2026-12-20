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
@Document(collection = "assets")
public class Asset {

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
    private String uploadedBy;

    private String storageKey;

    @Builder.Default
    private String thumbnailStorageKey = "";

    @Builder.Default
    private String thumbnailMimeType = "";

    @Builder.Default
    private String watermarkedStorageKey = "";

    @Builder.Default
    private String watermarkedMimeType = "";

    private String originalName;

    private String mimeType;

    private Long size;

    @Builder.Default
    private String category = "SOURCE_FILE";

    @Builder.Default
    private Integer version = 1;

    @Builder.Default
    private String visibility = "OWNER_VISIBLE";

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
