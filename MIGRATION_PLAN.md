# Archvizon Node.js -> Spring Boot Migration Plan (Completed)

## Goal
Migrate the full Node.js Express backend (`Archvizon/backend`) to Java 21 / Spring Boot 3.3.5 (`Archvizon-springboot-backend`) with 1:1 API contract, multi-tenant isolation, file/image processing, billing/change-order workflows, email delivery, real-time SSE, and security parity — leaving the Node.js codebase untouched.

## Completed Phases

1. **Legacy Cleanup & Stack Alignment**:
   - Removed 28 legacy/obsolete Spring Boot classes from an earlier snapshot (`CLIENT` role, `CLIENT_REVIEW` status, `Scene`, `Catalog`, `Staging`, `Render`, `/auth/register`).
   - Added dependencies for email (`spring-boot-starter-mail`), AWS S3/R2/B2 (`software.amazon.awssdk:s3`), and WebP support (`imageio-webp`).
   - Configured independent default `PORT=8080` and `MONGODB_URI=mongodb://127.0.0.1:27017/archvizon_springboot` with `.env` import support (`AppProperties`, `.env.example`).

2. **MongoDB Models & Repositories (16 Collections)**:
   - Migrated all 16 collections with `ObjectId` references (`FieldType.OBJECT_ID`), dual `_id`/`id` JSON serialization, and indexes including MongoDB TTL expiration on `RateLimit.expiresAt`.

3. **Security, Rate Limiting & Cross-Cutting Utilities**:
   - Stateless JWT filter supporting `Authorization: Bearer` and `archvizon_token` HttpOnly cookies, rejecting query-parameter tokens, and enforcing `ACTIVE` user & non-`SUSPENDED` workspace checks.
   - Distributed MongoDB TTL rate limiter (`auth`: 60/15m, `review`: 200/15m).
   - Centralized helpers for workspace access, plan quotas, magic-byte upload validation, pin coordinate resolution, commercial summaries, population, and safe file streaming.

4. **Infrastructure & Domain Services (19 Services / 17 Controllers)**:
   - Migrated Auth, Users, Organizations, Projects (agreements, invites, PDF invoice, review links, clarification), Service Requests, Assignments, Assets (presign/confirm + local/S3 stream), Deliverables (presign/confirm + image thumbnail & diagonal watermark variants), Pin Revisions & PM Assessment, Comments, Change Orders & Stripe Checkout/Webhook, Public Review Portal (`/api/v1/review/{token}...`), SSE Realtime, Analytics, Notifications, Email + Outbox retries, and Health Check.
   - Updated dual-studio idempotent `DataSeeder` (`@Profile("!test")`).

5. **Verification & Documentation**:
   - Executed `.\mvnw.cmd test` verifying 23 unit and MockMvc tests pass with 0 failures and 0 errors.
