# Migration Parity Track

| Area | Node.js Reference | Spring Boot Parity Status | Verification |
|---|---|---|---|
| Config, `.env`, Port `8080` | `src/config/env.js`, `app.js` | Complete (`AppProperties`, `application.yml`, `.env.example`) | Compiled & loaded cleanly |
| Security, Cookies, Rate Limiter | `middleware/auth.js`, `rbac.js`, `rateLimiter.js` | Complete (`JwtAuthenticationFilter`, `SecurityConfig`, `RateLimiterFilter`) | `SecurityAndStorageTests` passed |
| 16 Entities & Repositories | `src/models/*.js` | Complete (`entity/*.java`, `repository/*.java`) | Verified via compile & tests |
| Auth & Client Invites (10 endpoints) | `authService.js`, `authController.js` | Complete (`AuthController`, `AuthServiceImpl`) | `AuthControllerTest` passed |
| Users & Organizations (11 endpoints) | `userService.js`, `organizationService.js` | Complete (`UserController`, `OrganizationController`) | Compiled & scoped |
| Projects, Agreements, PDF Invoice | `projectService.js`, `invoiceService.js` | Complete (`ProjectController`, `InvoiceServiceImpl`) | `ReviewAndChangeOrderTests` PDF test passed |
| Service Requests & Assignments | `serviceRequestService.js`, `assignmentService.js` | Complete (`ServiceRequestController`, `AssignmentController`) | Compiled |
| Assets, Deliverables & Image Variants | `assetService.js`, `deliverableService.js`, `storageService.js`, `imageProcessingService.js` | Complete (`AssetController`, `DeliverableController`, `StorageServiceImpl`, `ImageProcessingServiceImpl`) | `SecurityAndStorageTests` passed |
| Pin Revisions, Scope Assessment & Comments | `revisionService.js`, `commentService.js`, `revisionHelpers.js` | Complete (`RevisionController`, `CommentController`, `RevisionHelper`) | `DomainServicesParityTests` & `ReviewAndChangeOrderTests` passed |
| Change Orders & Stripe Checkout/Webhook | `changeOrderService.js`, `paymentRoutes.js` | Complete (`ChangeOrderController`, `PaymentController`) | `ReviewAndChangeOrderTests` HMAC test passed |
| Public Review Portal (11 routes) | `reviewService.js`, `reviewController.js` | Complete (`ReviewController`, `ReviewServiceImpl`) | `DomainServicesParityTests` passed |
| Email (SMTP/Brevo + Outbox Retry) | `emailService.js`, `EmailOutbox.js` | Complete (`EmailServiceImpl` + `@Scheduled` retry) | `DomainServicesParityTests` XSS test passed |
| SSE Realtime, Notifications, Analytics, Health | `realtimeService.js`, `notificationService.js`, `analyticsService.js`, `routes/index.js` | Complete (`EventController`, `NotificationController`, `AnalyticsController`, `HealthController`) | `HealthControllerTest` passed |
| Dual-Studio Seeder | `utils/seed.js` | Complete (`DataSeeder`, `@Profile("!test")`) | Compiled cleanly |
