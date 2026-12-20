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

import java.time.Instant;
import java.time.temporal.ChronoUnit;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
@Document(collection = "emailoutboxes")
public class EmailOutbox {

    @Id
    private String id;

    private String to;

    private String subject;

    @Builder.Default
    private String text = "";

    @Builder.Default
    private String html = "";

    @Builder.Default
    @Indexed
    private String status = "PENDING";

    @Builder.Default
    private Integer attempts = 1;

    @Builder.Default
    private Integer maxAttempts = 5;

    @Builder.Default
    @Indexed
    private Instant nextRetryAt = Instant.now().plus(60, ChronoUnit.SECONDS);

    private Instant sentAt;

    @Builder.Default
    private String lastError = "";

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
