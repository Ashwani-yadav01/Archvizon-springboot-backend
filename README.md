# Archvizon — Spring Boot 3.x Backend (Java 21)

A production-grade architectural visualization studio and client-review backend migrated from Node.js (Express + Mongoose) to **Spring Boot 3.3.5** and **Java 21**, maintaining 1:1 API contract, security, integration, multi-tenant isolation, and database compatibility with the existing Next.js frontend while running independently on port `8080`.

---

## 1. Project Overview & Architecture

The application follows a clean, layered architecture with strict separation of concerns:

```text
com.archvizon
├── config/              # AppProperties (.env support), SecurityConfig, Async, Scheduling, DataSeeder
├── constant/            # Roles (FIRM_OWNER, VISUALIZATION_ARTIST, PROJECT_MANAGER, ADMIN), ProjectStatuses, PlanLimits
├── controller/          # 17 REST & SSE controllers under /api/v1
├── dto/
│   ├── request/         # Validated request payloads
│   └── response/        # ApiResponse, PaginationMetadata, ValidationErrorItem envelopes
├── entity/              # 16 MongoDB documents with ObjectId FKs and dual `_id` / `id` JSON serialization
├── exception/           # Custom exception hierarchy & @RestControllerAdvice GlobalExceptionHandler
├── repository/          # 16 Spring Data MongoDB repositories (including TTL RateLimit index)
├── security/            # JwtTokenProvider, JwtAuthenticationFilter (Bearer + HttpOnly cookie), RateLimiterFilter
├── service/
│   ├── interfaces/      # 19 service contracts
│   └── impl/            # 19 business & integration service implementations
└── util/                # WorkspaceAccessHelper, CommercialSummaryHelper, RevisionHelper, FileValidationUtil, StreamResponseHelper, PopulateHelper
```

### Key Features Implemented (1:1 Parity with Node.js Backend)
- **Multi-Tenant Workspace Isolation & Plan Quotas**: `Workspace` tenancy across all project/asset/deliverable/comment/revision/change-order queries, `SUSPENDED` workspace blocking, and `FREE`/`STARTER`/`PRO`/`ENTERPRISE` member/project/storage limits.
- **Authentication & HttpOnly Cookie Session**: `/api/v1/auth/register-firm`, `login`, `logout`, `me`, `profile`, `change-password`, `verify-email`, `forgot-password`, `reset-password`, and `accept-client-invite`, issuing JWTs in both response JSON and `archvizon_token` HttpOnly cookie (rejecting query-param tokens).
- **Project Agreements, Review Links & Invoices**: Immutable agreement locking (`agreement/lock`), client portal token acceptance (`agreement/accept`), private token-based review links (`review-link` + email dispatch), and zero-dependency PDF 1.4 invoice generation (`/invoice`).
- **Assets, Deliverables & Image Variants**: Local and AWS SDK v2 S3/R2/B2 storage with presign/confirm direct uploads, magic-byte header validation, SVG sanitization, JPEG thumbnail (`thumb`) and tiled diagonal watermarked (`watermark`) image variants, and `before/after` staging comparison (`/original`).
- **Pin-on-Image Revisions & Scope Assessment**: Percentage-coordinate pins (`0-100`), included round counting, PM scope assessment (`INCLUDED`, `ADDITIONAL_WORK`, `STUDIO_CORRECTION`), and artist execution gating until Change Orders are approved.
- **Change Orders & Stripe Checkout/Webhooks**: Change order lifecycle, deadline extension on approval, Stripe Checkout Session initialization via REST, and raw-body HMAC-SHA256 `Stripe-Signature` webhook verification.
- **Public Token Review Portal (`/api/v1/review/{token}...`)**: No-login client portal with live SSE, PDF invoice, watermarked/thumb/clean previews, multipart/JSON pin revisions, change order approval, and deliverable approval.
- **Real-Time SSE, Email Outbox & Analytics**: Server-Sent Events (`/api/v1/events/stream`, `/api/v1/review/{token}/events`), SMTP + Brevo HTTP API transactional emails with `EmailOutbox` retries (`@Scheduled`), and role-scoped KPI analytics.

---

## 2. Technology Stack

- **Language**: Java 21 (LTS)
- **Framework**: Spring Boot 3.3.5 (Web, Security, Validation, Mail, Actuator, Data MongoDB)
- **Object Storage**: Local filesystem & AWS SDK v2 S3 / Cloudflare R2 / Backblaze B2 (`software.amazon.awssdk:s3`)
- **Image Processing**: Java ImageIO + TwelveMonkeys WebP (`com.twelvemonkeys.imageio:imageio-webp`)
- **Security**: Spring Security 6.x, JJWT 0.12.6, BCrypt (`BCryptPasswordEncoder`), MongoDB TTL Rate Limiting
- **Testing**: JUnit 5, Mockito, MockMvc

---

## 3. Running Independently Alongside Node.js Backend

By default, the Spring Boot backend uses an independent port and database so it never conflicts with the Node.js backend (`5000` / `archvizon`):

- **Default Port**: `8080` (`PORT` env var)
- **Default MongoDB URI**: `mongodb://127.0.0.1:27018/archvizon_springboot` (`MONGODB_URI` env var — isolated Docker MongoDB on port `27018` + Mongo Express on `http://localhost:8082`; override in `.env` if connecting to a host MongoDB on `27017`)
- **Default Client CORS Origins**: `http://localhost:3000` (`CLIENT_URL` env var, comma-separated)
- **Config template**: Copy `.env.example` to `.env` in `Archvizon-springboot-backend/` and adjust as needed.

### Build, Test & Run

```bash
.\mvnw.cmd clean test
.\mvnw.cmd spring-boot:run
```

- Health check endpoint: `GET http://localhost:8080/api/v1/health` (verifies MongoDB connectivity and reports `storageProvider`, `emailConfigured`, and `uptime`).

### Demo Seed Accounts (`DataSeeder`, disabled in `test` profile)

| Studio | Role | Email | Password |
|---|---|---|---|
| **XYZ Visualizations** | ADMIN | `admin@xyzviz.com` | `Password123!` |
| **XYZ Visualizations** | PROJECT_MANAGER | `pm@xyzviz.com` | `Password123!` |
| **XYZ Visualizations** | VISUALIZATION_ARTIST | `artist@xyzviz.com` | `Password123!` |
| **ABC Developers (Client)** | FIRM_OWNER | `owner@xyzviz.com` | `Password123!` |
| **Lumen 3D Studio** | PROJECT_MANAGER | `pm@lumen3d.com` | `Password123!` |
| **Lumen Realty Pune** | FIRM_OWNER | `owner@lumen3d.com` | `Password123!` |

Private demo review portal token: `/review/xyz-gorakhpur-review-2026`.

---

## 4. Verification & Test Categories

Tests are organized by package and JUnit 5 `@Tag` annotations (`unit`, `web`, `integration`) with Maven Surefire & Failsafe configured in [pom.xml](./pom.xml):

- **Unit Tests (`com.archvizon.unit.*`, `@Tag("unit")`, 31 tests across 8 classes)**: Fast, isolated JUnit 5 + Mockito tests covering domain constants, auth, projects, assets/deliverables, organizations/users/analytics/comments, security/storage/image processing, commercial/invoice/revisions, and email XSS protection.
- **Web / Controller Tests (`com.archvizon.web.*`, `@Tag("web")`, 8 tests across 4 classes)**: MockMvc HTTP contract, cookie, multipart, and webhook signature tests (`AuthControllerWebTest`, `HealthControllerWebTest`, `PaymentControllerWebTest`, `ReviewControllerWebTest`).
- **Integration Tests (`com.archvizon.integration.*IT`, `@Tag("integration")`, 2 tests)**: Full `@SpringBootTest` + `@AutoConfigureMockMvc` end-to-end tests running against isolated MongoDB (`archvizon_springboot_test` via `application-test.yml`).

Run suites by category:
```bash
.\mvnw.cmd test                  # Runs unit + web tests offline (39/39 passed)
.\mvnw.cmd test -Dgroups=unit    # Runs only unit tests (31/31)
.\mvnw.cmd test -Dgroups=web     # Runs only controller MockMvc tests (8/8)
.\mvnw.cmd verify                # Runs unit + web (39) + integration tests (2) (requires Docker MongoDB)
```
- See [ENDPOINT_INVENTORY.md](./ENDPOINT_INVENTORY.md) and [TRACK.md](./TRACK.md) for full endpoint and parity tracking.
