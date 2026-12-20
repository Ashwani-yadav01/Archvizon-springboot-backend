package com.archvizon.entity;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
@Document(collection = "ratelimits")
public class RateLimit {

    @Id
    private String id;

    @Indexed(unique = true)
    private String key;

    @Builder.Default
    private Integer count = 1;

    private Long resetTime;

    @Indexed(expireAfter = "0s")
    private Instant expiresAt;
}
