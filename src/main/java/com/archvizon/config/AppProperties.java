package com.archvizon.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Data
@Configuration
@ConfigurationProperties(prefix = "archvizon")
public class AppProperties {

    private String env = "development";
    private String clientUrls = "http://localhost:3000";
    private Jwt jwt = new Jwt();
    private Upload upload = new Upload();
    private Storage storage = new Storage();
    private S3 s3 = new S3();
    private Stripe stripe = new Stripe();
    private Email email = new Email();

    public String getPrimaryClientUrl() {
        if (clientUrls == null || clientUrls.isBlank()) {
            return "http://localhost:3000";
        }
        String first = clientUrls.split(",")[0].trim().replaceAll("/+$", "");
        return first.isEmpty() ? "http://localhost:3000" : first;
    }

    public boolean isProduction() {
        return "production".equalsIgnoreCase(env);
    }

    @Data
    public static class Jwt {
        private String secret = "archvizon_jwt_super_secret_development_key_change_in_production";
        private long expirationMs = 604800000L;
    }

    @Data
    public static class Upload {
        private String dir = "uploads";
        private int maxSizeMb = 50;
    }

    @Data
    public static class Storage {
        private String provider = "local";
    }

    @Data
    public static class S3 {
        private String bucket = "";
        private String region = "auto";
        private String endpoint = "";
        private String accessKeyId = "";
        private String secretAccessKey = "";
    }

    @Data
    public static class Stripe {
        private String secretKey = "";
        private String webhookSecret = "";
    }

    @Data
    public static class Email {
        private String host = "";
        private int port = 587;
        private String user = "";
        private String pass = "";
        private String brevoApiKey = "";
        private String from = "noreply@archvizon.com";
        private String fromName = "Archvizon";
    }
}
