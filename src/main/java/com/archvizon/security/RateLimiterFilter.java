package com.archvizon.security;

import com.archvizon.entity.RateLimit;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.http.MediaType;
import org.springframework.lang.NonNull;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

@Slf4j
@Component
@RequiredArgsConstructor
public class RateLimiterFilter extends OncePerRequestFilter {

    private static final long WINDOW_MS = 15L * 60L * 1000L;
    private static final int AUTH_MAX = 60;
    private static final int REVIEW_MAX = 200;

    private static final Set<String> AUTH_LIMITED_PATHS = Set.of(
        "/api/v1/auth/register-firm",
        "/api/v1/auth/login",
        "/api/v1/auth/forgot-password",
        "/api/v1/auth/reset-password",
        "/api/v1/auth/verify-email",
        "/api/v1/auth/resend-verification",
        "/api/v1/auth/accept-client-invite"
    );

    private final MongoTemplate mongoTemplate;
    private final ObjectMapper objectMapper;
    private final Environment environment;

    private final ConcurrentHashMap<String, MemoryRecord> fallbackStore = new ConcurrentHashMap<>();

    private static final class MemoryRecord {
        int count;
        long resetTime;

        MemoryRecord(int count, long resetTime) {
            this.count = count;
            this.resetTime = resetTime;
        }
    }

    @Override
    protected void doFilterInternal(
        @NonNull HttpServletRequest request,
        @NonNull HttpServletResponse response,
        @NonNull FilterChain filterChain
    ) throws ServletException, IOException {
        if (environment.acceptsProfiles(Profiles.of("test"))) {
            filterChain.doFilter(request, response);
            return;
        }

        String path = request.getRequestURI();
        String prefix = null;
        int max = 0;
        String limitMessage = "Too many requests, please try again later.";

        if (AUTH_LIMITED_PATHS.contains(path)) {
            prefix = "auth";
            max = AUTH_MAX;
            limitMessage = "Too many authentication attempts. Please try again after 15 minutes.";
        } else if (path != null && path.startsWith("/api/v1/review/")) {
            prefix = "review";
            max = REVIEW_MAX;
            limitMessage = "Too many review portal requests. Please try again shortly.";
        }

        if (prefix == null) {
            filterChain.doFilter(request, response);
            return;
        }

        String ip = extractClientIp(request);
        String key = prefix + ":" + ip;
        long now = System.currentTimeMillis();

        int count;
        long resetTime;

        try {
            RateLimit doc = incrementInMongo(key, now);
            count = doc.getCount() != null ? doc.getCount() : 1;
            resetTime = doc.getResetTime() != null ? doc.getResetTime() : (now + WINDOW_MS);
        } catch (Exception ex) {
            MemoryRecord rec = incrementInMemory(key, now);
            count = rec.count;
            resetTime = rec.resetTime;
        }

        int remaining = Math.max(0, max - count);
        long retryAfterSeconds = Math.max(1L, (long) Math.ceil((resetTime - now) / 1000.0));

        response.setHeader("X-RateLimit-Limit", String.valueOf(max));
        response.setHeader("X-RateLimit-Remaining", String.valueOf(remaining));
        response.setHeader("X-RateLimit-Reset", String.valueOf((long) Math.ceil(resetTime / 1000.0)));

        if (count > max) {
            response.setHeader("Retry-After", String.valueOf(retryAfterSeconds));
            response.setStatus(429);
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("success", false);
            body.put("message", limitMessage);
            body.put("retryAfter", retryAfterSeconds);
            response.getOutputStream().write(objectMapper.writeValueAsBytes(body));
            return;
        }

        filterChain.doFilter(request, response);
    }

    private RateLimit incrementInMongo(String key, long now) {
        long nextReset = now + WINDOW_MS;
        Instant expiresAt = Instant.ofEpochMilli(nextReset);

        Query activeQuery = new Query(Criteria.where("key").is(key).and("resetTime").gt(now));
        Update incUpdate = new Update().inc("count", 1);
        FindAndModifyOptions options = FindAndModifyOptions.options().returnNew(true);

        RateLimit doc = mongoTemplate.findAndModify(activeQuery, incUpdate, options, RateLimit.class);
        if (doc != null) {
            return doc;
        }

        Query keyQuery = new Query(Criteria.where("key").is(key));
        Update resetUpdate = new Update()
            .set("count", 1)
            .set("resetTime", nextReset)
            .set("expiresAt", expiresAt);
        return mongoTemplate.findAndModify(
            keyQuery,
            resetUpdate,
            FindAndModifyOptions.options().upsert(true).returnNew(true),
            RateLimit.class
        );
    }

    private MemoryRecord incrementInMemory(String key, long now) {
        return fallbackStore.compute(key, (k, existing) -> {
            if (existing == null || now > existing.resetTime) {
                return new MemoryRecord(1, now + WINDOW_MS);
            }
            existing.count += 1;
            return existing;
        });
    }

    private String extractClientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        String remote = request.getRemoteAddr();
        return remote != null ? remote : "unknown";
    }
}
