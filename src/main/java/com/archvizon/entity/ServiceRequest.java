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
@Document(collection = "servicerequests")
public class ServiceRequest {

    @Id
    private String id;

    @Indexed
    @Field(targetType = FieldType.OBJECT_ID)
    private String projectId;

    private String serviceType;

    @Builder.Default
    private Requirements requirements = new Requirements();

    @Builder.Default
    private StylePreferences stylePreferences = new StylePreferences();

    @Builder.Default
    private OutputSpecifications outputSpecifications = new OutputSpecifications();

    @Builder.Default
    private String status = "PENDING";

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
    public static class Requirements {
        @Builder.Default
        private List<String> viewTypes = new ArrayList<>();
        @Builder.Default
        private String dayNight = "DAY";
        @Builder.Default
        private List<String> roomTypes = new ArrayList<>();
        @Builder.Default
        private String furnitureStyle = "";
        @Builder.Default
        private String colorPalette = "";
        @Builder.Default
        private String walkthroughType = "";
        @Builder.Default
        private String notes = "";
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class StylePreferences {
        @Builder.Default
        private List<String> references = new ArrayList<>();
        @Builder.Default
        private String notes = "";
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class OutputSpecifications {
        @Builder.Default
        private String resolution = "4K";
        @Builder.Default
        private List<String> formats = new ArrayList<>();
        @Builder.Default
        private String aspectRatio = "16:9";
    }
}
