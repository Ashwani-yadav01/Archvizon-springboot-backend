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
@Document(collection = "comments")
public class Comment {

    @Id
    private String id;

    @Indexed
    @Field(targetType = FieldType.OBJECT_ID)
    private String projectId;

    @Indexed
    @Field(targetType = FieldType.OBJECT_ID)
    private String workspaceId;

    @Indexed
    @Field(targetType = FieldType.OBJECT_ID)
    private String deliverableId;

    @Indexed
    @Field(targetType = FieldType.OBJECT_ID)
    private String authorId;

    private String message;

    @Builder.Default
    private Boolean isInternal = false;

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
