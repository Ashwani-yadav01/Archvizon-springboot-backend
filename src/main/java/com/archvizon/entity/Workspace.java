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
@Document(collection = "workspaces")
public class Workspace {

    @Id
    private String id;

    private String name;

    @Indexed(unique = true)
    private String slug;

    @Builder.Default
    private Branding branding = new Branding();

    @Builder.Default
    private String plan = "FREE";

    @Builder.Default
    @Indexed
    private String status = "ACTIVE";

    @Indexed
    @Field(targetType = FieldType.OBJECT_ID)
    private String ownerId;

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
    public static class Branding {
        @Builder.Default
        private String brandName = "";
        @Builder.Default
        private String logoUrl = "";
        @Builder.Default
        private String primaryColor = "#0284c7";
    }
}
