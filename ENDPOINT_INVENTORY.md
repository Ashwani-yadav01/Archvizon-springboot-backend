# Archvizon Spring Boot API — Complete Endpoint Inventory (`/api/v1`)

All **17 controllers** are mapped under `/api/v1` with 1:1 parity to the Node.js Express backend (`backend/src/routes/*.js`).

## 1. System & Real-Time Events
- `GET /api/v1/health` — HealthController (MongoDB ping, uptime, `storageProvider`, `emailConfigured`; returns `200` or `503`)
- `GET /api/v1/events/stream?projectId=...` — EventController (Authenticated `text/event-stream` SSE with user & optional project subscription)

## 2. Authentication (`AuthController` — `/api/v1/auth`)
- `POST /api/v1/auth/register-firm` — Register new Workspace + Organization + `FIRM_OWNER`, sets `archvizon_token` cookie
- `POST /api/v1/auth/login` — Authenticate credentials, sets `archvizon_token` cookie
- `POST /api/v1/auth/logout` — Clear `archvizon_token` cookie
- `GET /api/v1/auth/me` — Authenticated user + workspace/organization summary
- `POST /api/v1/auth/forgot-password` — Generate SHA-256 reset token + dispatch reset email
- `POST /api/v1/auth/reset-password` — Reset password using token
- `PUT /api/v1/auth/profile` — Update user name/organization
- `PUT /api/v1/auth/change-password` — Verify current password and update hash
- `POST /api/v1/auth/verify-email` — Verify account email via token
- `POST /api/v1/auth/accept-client-invite` — Accept `ClientInvite`, register/attach external client account, set auth cookie

## 3. Users (`UserController` — `/api/v1/users`)
- `GET /api/v1/users` — Workspace-scoped / org-scoped user directory with filters & pagination
- `GET /api/v1/users/{id}` — Retrieve user profile (tenant-guarded)
- `PATCH /api/v1/users/{id}/role` — Admin-only role update (with self-demotion guard)
- `PATCH /api/v1/users/{id}/status` — Admin-only account status update (`ACTIVE` / `SUSPENDED` / `INVITED`)

## 4. Organizations & Team Provisioning (`OrganizationController` — `/api/v1/organizations`)
- `GET /api/v1/organizations/me` — Current user organization & workspace plan limits
- `PUT /api/v1/organizations/{id}` — Update organization details
- `GET /api/v1/organizations/{id}/members` — List organization members
- `POST /api/v1/organizations/{id}/members` — Invite / link member (plan-quota enforced)
- `POST /api/v1/organizations/{id}/provision` — Provision internal staff or client member
- `PATCH /api/v1/organizations/{id}/members/{userId}` — Update member role or account status
- `DELETE /api/v1/organizations/{id}/members/{userId}` — Remove member & revoke workspace project assignments

## 5. Projects, Briefs, Agreements & Invites (`ProjectController` — `/api/v1/projects`)
- `POST /api/v1/projects` — Create project (plan quota & status check)
- `GET /api/v1/projects` — List scoped projects with filters (`status`, `propertyType`, `search`, `ownerId`, `assignedTo`, `page`, `limit`)
- `GET /api/v1/projects/{id}` — Project details, service requests, assignments, commercial summary, activity logs
- `PUT /api/v1/projects/{id}` — Update project (locked agreement field enforcement)
- `DELETE /api/v1/projects/{id}` — Delete project & cascade cleanup
- `POST /api/v1/projects/{id}/submit` — Submit DRAFT project brief
- `POST /api/v1/projects/{id}/duplicate` — Clone project & service requests
- `PATCH /api/v1/projects/{id}/thumbnail` & `PUT /api/v1/projects/{id}/thumbnail` — Set thumbnail image
- `POST /api/v1/projects/{id}/agreement/lock` — Lock agreement terms with activity diff audit
- `POST /api/v1/projects/{id}/client-invites` — Create & email private external client invitation
- `GET /api/v1/projects/{id}/invoice` — Generate and download PDF 1.4 commercial invoice
- `POST /api/v1/projects/{id}/review-link` — Generate/enable private review token
- `DELETE /api/v1/projects/{id}/review-link` — Revoke private review link
- `POST /api/v1/projects/{id}/review-link/send` — Dispatch review portal email
- `PATCH /api/v1/projects/{id}/status` — Role- and lifecycle-validated status transition
- `POST /api/v1/projects/{id}/clarification/respond` — Submit clarification answer from `AWAITING_INFORMATION`

## 6. Service Requests & Team Assignments (`ServiceRequestController`, `AssignmentController`)
- `GET /api/v1/projects/{projectId}/service-requests`
- `POST /api/v1/projects/{projectId}/service-requests`
- `PUT /api/v1/projects/{projectId}/service-requests/{serviceId}`
- `DELETE /api/v1/projects/{projectId}/service-requests/{serviceId}`
- `GET /api/v1/projects/{projectId}/assignments`
- `POST /api/v1/projects/{projectId}/assignments`
- `DELETE /api/v1/projects/{projectId}/assignments/{assignmentId}`

## 7. Assets & Deliverables (`AssetController`, `DeliverableController`)
- `POST /api/v1/projects/{projectId}/assets/presign` & `POST /api/v1/projects/{projectId}/assets/confirm`
- `POST /api/v1/projects/{projectId}/assets` (multipart) & `GET /api/v1/projects/{projectId}/assets`
- `GET /api/v1/assets/{id}/download` (supports S3 302 / `?format=json` / stream)
- `DELETE /api/v1/projects/{projectId}/assets/{assetId}`
- `GET /api/v1/projects/{projectId}/deliverables`
- `POST /api/v1/projects/{projectId}/deliverables/presign` & `POST /api/v1/projects/{projectId}/deliverables/confirm`
- `POST /api/v1/projects/{projectId}/deliverables` (multipart + thumbnail/watermark generation)
- `GET /api/v1/deliverables/{id}`
- `POST /api/v1/deliverables/{id}/versions/presign` & `POST /api/v1/deliverables/{id}/versions/confirm`
- `POST /api/v1/deliverables/{id}/versions` (multipart)
- `PATCH /api/v1/deliverables/{id}/status`
- `GET /api/v1/deliverables/{id}/download` & `GET /api/v1/deliverables/{id}/preview?variant=thumb|watermark|clean`

## 8. Revisions, Approvals & Comments (`RevisionController`, `CommentController`)
- `POST /api/v1/deliverables/{deliverableId}/revisions` (supports percentage `pin` coordinates)
- `GET /api/v1/deliverables/{deliverableId}/revisions` (filters pending/unapproved CO work from artists)
- `GET /api/v1/projects/{projectId}/revisions`
- `PATCH /api/v1/revisions/{revisionId}/assess` (PM/Admin classification)
- `PATCH /api/v1/revisions/{revisionId}/respond`
- `POST /api/v1/deliverables/{deliverableId}/approve`
- `POST /api/v1/projects/{projectId}/complete`
- `GET /api/v1/projects/{projectId}/comments` & `POST /api/v1/projects/{projectId}/comments`
- `DELETE /api/v1/comments/{commentId}` & `DELETE /api/v1/projects/{projectId}/comments/{commentId}`

## 9. Change Orders & Stripe Webhooks (`ChangeOrderController`, `PaymentController`)
- `GET /api/v1/projects/{projectId}/change-orders`
- `POST /api/v1/projects/{projectId}/change-orders`
- `POST /api/v1/change-orders/{changeOrderId}/respond`
- `PATCH /api/v1/change-orders/{changeOrderId}/payment`
- `POST /api/v1/change-orders/{changeOrderId}/checkout`
- `POST /api/v1/payments/stripe/webhook` (Raw-body HMAC-SHA256 signature verification)

## 10. Public Client Review Portal (`ReviewController` — `/api/v1/review/{token}`)
- `GET /api/v1/review/{token}`
- `GET /api/v1/review/{token}/events` (`text/event-stream`)
- `GET /api/v1/review/{token}/invoice` (`application/pdf`)
- `GET /api/v1/review/{token}/deliverables/{deliverableId}/preview`
- `GET /api/v1/review/{token}/deliverables/{deliverableId}/original`
- `GET /api/v1/review/{token}/deliverables/{deliverableId}/download`
- `POST /api/v1/review/{token}/deliverables/{deliverableId}/revisions` (JSON & multipart attachment)
- `GET /api/v1/review/{token}/revisions/{revisionId}/attachment`
- `POST /api/v1/review/{token}/deliverables/{deliverableId}/approve`
- `POST /api/v1/review/{token}/change-orders/{changeOrderId}/respond`
- `POST /api/v1/review/{token}/agreement/accept`

## 11. Notifications & Analytics (`NotificationController`, `AnalyticsController`)
- `GET /api/v1/notifications`, `PATCH /api/v1/notifications/{id}/read`, `PATCH /api/v1/notifications/read-all`
- `GET /api/v1/analytics/overview`, `/status-distribution`, `/services`, `/velocity`, `/risks`
