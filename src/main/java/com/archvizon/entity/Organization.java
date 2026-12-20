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
@Document(collection = "organizations")
public class Organization {

    @Id
    private String id;

    private String name;

    @Builder.Default
    private String organizationType = "DEVELOPER";

    private String contactEmail;

    @Builder.Default
    private String phone = "";

    @Builder.Default
    private Address address = new Address();

    @Indexed
    @Field(targetType = FieldType.OBJECT_ID)
    private String ownerId;

    @Indexed
    @Field(targetType = FieldType.OBJECT_ID)
    private String workspaceId;

    @Builder.Default
    @Indexed
    @Field(targetType = FieldType.OBJECT_ID)
    private List<String> memberIds = new ArrayList<>();

    @Builder.Default
    private Settings settings = new Settings();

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
    public static class Address {
        @Builder.Default
        private String street = "";
        @Builder.Default
        private String city = "";
        @Builder.Default
        private String country = "";
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class Settings {
        @Builder.Default
        private Integer defaultDeadlineDays = 14;
        @Builder.Default
        private Boolean notifyAllMembers = true;
    }
}
