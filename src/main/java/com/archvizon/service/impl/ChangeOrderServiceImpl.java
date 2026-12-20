package com.archvizon.service.impl;

import com.archvizon.config.AppProperties;
import com.archvizon.constant.Roles;
import com.archvizon.dto.request.CreateChangeOrderRequest;
import com.archvizon.dto.request.RecordPaymentRequest;
import com.archvizon.dto.request.RespondChangeOrderRequest;
import com.archvizon.entity.ActivityLog;
import com.archvizon.entity.Assignment;
import com.archvizon.entity.ChangeOrder;
import com.archvizon.entity.Project;
import com.archvizon.entity.RevisionRequest;
import com.archvizon.entity.User;
import com.archvizon.exception.BadGatewayException;
import com.archvizon.exception.BadRequestException;
import com.archvizon.exception.ForbiddenException;
import com.archvizon.exception.NotImplementedException;
import com.archvizon.exception.ResourceNotFoundException;
import com.archvizon.repository.ActivityLogRepository;
import com.archvizon.repository.AssignmentRepository;
import com.archvizon.repository.ChangeOrderRepository;
import com.archvizon.repository.ProjectRepository;
import com.archvizon.repository.RevisionRequestRepository;
import com.archvizon.repository.UserRepository;
import com.archvizon.service.interfaces.ChangeOrderService;
import com.archvizon.service.interfaces.EmailService;
import com.archvizon.service.interfaces.NotificationService;
import com.archvizon.service.interfaces.RealtimeService;
import com.archvizon.util.CommercialSummaryHelper;
import com.archvizon.util.ObjectIdValidator;
import com.archvizon.util.PopulateHelper;
import com.archvizon.util.RevisionHelper;
import com.archvizon.util.WorkspaceAccessHelper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestClient;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;

@Service
@RequiredArgsConstructor
public class ChangeOrderServiceImpl implements ChangeOrderService {

    private static final List<String> VALID_PAYMENT_STATUSES = List.of("UNPAID", "PENDING", "PAID", "WAIVED");

    private final ChangeOrderRepository changeOrderRepository;
    private final RevisionRequestRepository revisionRequestRepository;
    private final ProjectRepository projectRepository;
    private final AssignmentRepository assignmentRepository;
    private final ActivityLogRepository activityLogRepository;
    private final UserRepository userRepository;
    private final NotificationService notificationService;
    private final EmailService emailService;
    private final RealtimeService realtimeService;
    private final WorkspaceAccessHelper workspaceAccessHelper;
    private final PopulateHelper populateHelper;
    private final AppProperties appProperties;
    private final ObjectMapper objectMapper;

    @Override
    public Map<String, Object> getProjectChangeOrders(User user, String projectId) {
        String validProjectId = ObjectIdValidator.requireValid(projectId, "Invalid project ID format");
        Project project = projectRepository.findById(validProjectId)
            .orElseThrow(() -> new ResourceNotFoundException("Project not found"));

        workspaceAccessHelper.assertWorkspaceAccess(user, project.getWorkspaceId(), "project");

        if (Roles.VISUALIZATION_ARTIST.equals(user.getRole())) {
            throw new ForbiddenException("Access denied: Commercial change orders are visible only to studio managers and clients");
        }

        String userId = user.getId();
        boolean isOwner = userId.equals(project.getOwnerId());
        boolean isSameOrg = user.getOrganizationId() != null
            && project.getOrganizationId() != null
            && user.getOrganizationId().equals(project.getOrganizationId());
        if (Roles.FIRM_OWNER.equals(user.getRole()) && !isOwner && !isSameOrg) {
            throw new ForbiddenException("Access denied: You do not have permission to view change orders for this project");
        }

        List<ChangeOrder> changeOrders = changeOrderRepository.findByProjectIdOrderByCreatedAtDesc(project.getId());
        List<RevisionRequest> revisions = revisionRequestRepository.findByProjectId(project.getId());

        Map<String, Object> commercialSummary = CommercialSummaryHelper.computeCommercialSummary(project, revisions, changeOrders);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("changeOrders", populateHelper.populateChangeOrders(changeOrders));
        result.put("commercialSummary", commercialSummary);
        return result;
    }

    @Override
    public Map<String, Object> createChangeOrder(User user, String projectId, CreateChangeOrderRequest request) {
        if (!Roles.PROJECT_MANAGER.equals(user.getRole()) && !Roles.ADMIN.equals(user.getRole())) {
            throw new ForbiddenException("Access denied: Only Project Managers or Admins can create Change Orders");
        }
        String validProjectId = ObjectIdValidator.requireValid(projectId, "Invalid project ID format");
        if (request == null || request.getTitle() == null || request.getTitle().isBlank()) {
            throw new BadRequestException("Change Order title is required");
        }

        Project project = projectRepository.findById(validProjectId)
            .orElseThrow(() -> new ResourceNotFoundException("Project not found"));
        workspaceAccessHelper.assertWorkspaceAccess(user, project.getWorkspaceId(), "project");

        List<String> validRevisionIds = request.getRevisionRequestIds() != null
            ? request.getRevisionRequestIds().stream().filter(ObjectIdValidator::isValid).toList()
            : List.of();

        List<RevisionRequest> linkedRevisions = validRevisionIds.isEmpty()
            ? List.of()
            : revisionRequestRepository.findAllById(validRevisionIds).stream()
                .filter(r -> project.getId().equals(r.getProjectId()))
                .toList();

        double computedAdditionalAmount = request.getAdditionalAmount() != null
            ? request.getAdditionalAmount()
            : linkedRevisions.stream().mapToDouble(r -> r.getAdditionalCost() != null ? r.getAdditionalCost() : 0.0).sum();

        if (Double.isNaN(computedAdditionalAmount) || computedAdditionalAmount < 0) {
            throw new BadRequestException("Additional amount must be a non-negative number");
        }

        int computedDeadlineImpact = request.getDeadlineImpactDays() != null
            ? request.getDeadlineImpactDays()
            : linkedRevisions.stream().mapToInt(r -> r.getDeadlineImpactDays() != null ? r.getDeadlineImpactDays() : 0).sum();

        if (computedDeadlineImpact < 0) {
            throw new BadRequestException("Deadline impact days must be a non-negative number");
        }

        List<ChangeOrder> existingApproved = changeOrderRepository.findByProjectIdAndStatus(project.getId(), "APPROVED");
        double priorApprovedSum = existingApproved.stream()
            .mapToDouble(co -> co.getAdditionalAmount() != null ? co.getAdditionalAmount() : 0.0)
            .sum();

        double budget = project.getAgreement() != null && project.getAgreement().getBudget() != null
            ? project.getAgreement().getBudget()
            : 0.0;
        double originalProjectPrice = budget + priorApprovedSum;
        double revisedProjectPrice = originalProjectPrice + computedAdditionalAmount;
        String currency = project.getAgreement() != null && project.getAgreement().getCurrency() != null
            && !project.getAgreement().getCurrency().isBlank()
            ? project.getAgreement().getCurrency()
            : "INR";

        String workspaceId = project.getWorkspaceId() != null ? project.getWorkspaceId() : user.getWorkspaceId();

        ChangeOrder co = ChangeOrder.builder()
            .workspaceId(workspaceId)
            .projectId(project.getId())
            .revisionRequestIds(linkedRevisions.stream().map(RevisionRequest::getId).toList())
            .title(request.getTitle().trim())
            .reason(request.getReason() != null ? request.getReason().trim() : "")
            .currency(currency)
            .originalProjectPrice(originalProjectPrice)
            .additionalAmount(computedAdditionalAmount)
            .revisedProjectPrice(revisedProjectPrice)
            .deadlineImpactDays(computedDeadlineImpact)
            .status("AWAITING_APPROVAL")
            .createdBy(user.getId())
            .build();

        ChangeOrder saved = changeOrderRepository.save(co);

        if (!linkedRevisions.isEmpty()) {
            for (RevisionRequest rev : linkedRevisions) {
                rev.setChangeOrderId(saved.getId());
            }
            revisionRequestRepository.saveAll(linkedRevisions);
        }

        if (project.getOwnerId() != null) {
            notificationService.createNotification(
                project.getOwnerId(),
                "CHANGE_ORDER_CREATED",
                "Additional Work Proposal: " + saved.getTitle(),
                "A Change Order for " + currency + " " + computedAdditionalAmount + " is awaiting your approval on " + project.getName() + ".",
                project.getId()
            );

            try {
                userRepository.findById(project.getOwnerId()).ifPresent(ownerUser -> {
                    if (ownerUser.getEmail() != null && !ownerUser.getEmail().isBlank()) {
                        String primaryOrigin = appProperties.getPrimaryClientUrl();
                        String reviewUrl = project.getReviewToken() != null && Boolean.TRUE.equals(project.getReviewLinkEnabled())
                            ? primaryOrigin + "/review/" + project.getReviewToken()
                            : "";
                        String clientName = project.getAgreement() != null && project.getAgreement().getClientName() != null
                            && !project.getAgreement().getClientName().isBlank()
                            ? project.getAgreement().getClientName()
                            : ownerUser.getName();
                        emailService.sendChangeOrderCreatedEmail(
                            ownerUser.getEmail(),
                            clientName,
                            project.getName(),
                            saved.getTitle(),
                            currency,
                            originalProjectPrice,
                            computedAdditionalAmount,
                            revisedProjectPrice,
                            reviewUrl
                        );
                    }
                });
            } catch (Exception ignored) {}
        }

        activityLogRepository.save(ActivityLog.builder()
            .actorId(user.getId())
            .actorName(user.getName() != null ? user.getName() : "")
            .projectId(project.getId())
            .workspaceId(workspaceId)
            .action("CHANGE_ORDER_CREATED")
            .entityType("CHANGE_ORDER")
            .entityId(saved.getId())
            .metadata(Map.of(
                "title", saved.getTitle(),
                "originalProjectPrice", originalProjectPrice,
                "additionalAmount", computedAdditionalAmount,
                "revisedProjectPrice", revisedProjectPrice,
                "revisionCount", linkedRevisions.size()
            ))
            .build());

        return populateHelper.populateChangeOrders(List.of(saved)).get(0);
    }

    @Override
    public Map<String, Object> respondToChangeOrder(User user, String changeOrderId, RespondChangeOrderRequest request) {
        String validId = ObjectIdValidator.requireValid(changeOrderId, "Invalid change order ID format");
        String normalizedDecision = RevisionHelper.normalizeChangeOrderDecision(request != null ? request.getDecision() : null);
        if (normalizedDecision == null) {
            throw new BadRequestException("Decision must be either 'APPROVED' or 'REJECTED'");
        }

        ChangeOrder co = changeOrderRepository.findById(validId)
            .orElseThrow(() -> new ResourceNotFoundException("Change Order not found"));
        Project project = projectRepository.findById(co.getProjectId())
            .orElseThrow(() -> new ResourceNotFoundException("Project not found"));

        workspaceAccessHelper.assertWorkspaceAccess(user, project.getWorkspaceId(), "project");

        String userId = user.getId();
        boolean isOwner = userId.equals(project.getOwnerId());
        boolean isSameOrg = user.getOrganizationId() != null
            && project.getOrganizationId() != null
            && user.getOrganizationId().equals(project.getOrganizationId());
        if (!isOwner && !isSameOrg && !Roles.ADMIN.equals(user.getRole())) {
            throw new ForbiddenException("Access denied: Only the client owner or admin can approve or decline a Change Order");
        }

        if (!"AWAITING_APPROVAL".equals(co.getStatus())) {
            throw new BadRequestException("Change Order has already been " + co.getStatus().toLowerCase());
        }

        String respondedByName = request.getRespondedByName() != null && !request.getRespondedByName().isBlank()
            ? request.getRespondedByName().trim()
            : (user.getName() != null && !user.getName().isBlank() ? user.getName().trim() : "Client");

        co.setStatus(normalizedDecision);
        co.setRespondedBy(user.getId());
        co.setRespondedByName(respondedByName);
        co.setRespondedAt(Instant.now());
        co.setResponseNotes(request.getResponseNotes() != null ? request.getResponseNotes().trim() : "");
        ChangeOrder saved = changeOrderRepository.save(co);

        Instant previousDeadline = null;
        Instant newDeadline = null;
        boolean deadlineInitializedFromApproval = false;
        int impactDays = saved.getDeadlineImpactDays() != null ? saved.getDeadlineImpactDays() : 0;
        if ("APPROVED".equals(normalizedDecision) && impactDays > 0) {
            if (project.getDeadline() != null) {
                previousDeadline = project.getDeadline();
                newDeadline = previousDeadline.plus(impactDays, ChronoUnit.DAYS);
            } else {
                deadlineInitializedFromApproval = true;
                newDeadline = Instant.now().plus(impactDays, ChronoUnit.DAYS);
            }
            project.setDeadline(newDeadline);
            projectRepository.save(project);
        }

        String workspaceId = project.getWorkspaceId() != null ? project.getWorkspaceId() : user.getWorkspaceId();
        notificationService.notifyStaff(
            "CHANGE_ORDER_RESPONDED",
            "Change Order " + normalizedDecision + ": " + saved.getTitle(),
            saved.getRespondedByName() + " marked \"" + saved.getTitle() + "\" as " + normalizedDecision + ".",
            project.getId(),
            workspaceId
        );

        if ("APPROVED".equals(normalizedDecision)) {
            List<Assignment> assignments = assignmentRepository.findByProjectId(project.getId());
            for (Assignment assign : assignments) {
                notificationService.createNotification(
                    assign.getAssignedTo(),
                    "CHANGE_ORDER_RESPONDED",
                    "Additional Work Approved: " + saved.getTitle(),
                    "Client approved \"" + saved.getTitle() + "\". You may now execute the approved scope changes.",
                    project.getId()
                );
            }
        }

        if (saved.getCreatedBy() != null) {
            try {
                userRepository.findById(saved.getCreatedBy()).ifPresent(creator -> {
                    if (creator.getEmail() != null && !creator.getEmail().isBlank()) {
                        emailService.sendChangeOrderDecisionEmail(
                            creator.getEmail(),
                            creator.getName(),
                            project.getName(),
                            saved.getTitle(),
                            normalizedDecision,
                            saved.getRespondedByName(),
                            saved.getCurrency() != null ? saved.getCurrency() : "INR",
                            saved.getRevisedProjectPrice() != null ? saved.getRevisedProjectPrice() : 0.0
                        );
                    }
                });
            } catch (Exception ignored) {}
        }

        Map<String, Object> logMeta = new LinkedHashMap<>();
        logMeta.put("title", saved.getTitle());
        logMeta.put("additionalAmount", saved.getAdditionalAmount());
        logMeta.put("revisedProjectPrice", saved.getRevisedProjectPrice());
        logMeta.put("decision", normalizedDecision);
        logMeta.put("responseNotes", saved.getResponseNotes());
        if (newDeadline != null) {
            logMeta.put("previousDeadline", previousDeadline);
            logMeta.put("newDeadline", newDeadline);
            logMeta.put("deadlineImpactDays", impactDays);
            logMeta.put("deadlineInitializedFromApproval", deadlineInitializedFromApproval);
        }

        activityLogRepository.save(ActivityLog.builder()
            .actorId(user.getId())
            .actorName(saved.getRespondedByName())
            .projectId(project.getId())
            .workspaceId(workspaceId)
            .action("APPROVED".equals(normalizedDecision) ? "CHANGE_ORDER_APPROVED" : "CHANGE_ORDER_REJECTED")
            .entityType("CHANGE_ORDER")
            .entityId(saved.getId())
            .metadata(logMeta)
            .build());

        return populateHelper.populateChangeOrders(List.of(saved)).get(0);
    }

    @Override
    public ChangeOrder recordPayment(User user, String changeOrderId, RecordPaymentRequest request) {
        if (!Roles.ADMIN.equals(user.getRole()) && !Roles.PROJECT_MANAGER.equals(user.getRole())) {
            throw new ForbiddenException("Access denied: Only Project Managers or Admins can update payment status");
        }
        String validId = ObjectIdValidator.requireValid(changeOrderId, "Invalid change order ID format");

        String rawStatus = request != null && request.getPaymentStatus() != null ? request.getPaymentStatus() : "PAID";
        String normalizedStatus = rawStatus.trim().toUpperCase();
        if (!VALID_PAYMENT_STATUSES.contains(normalizedStatus)) {
            throw new BadRequestException("Invalid paymentStatus. Must be one of: " + String.join(", ", VALID_PAYMENT_STATUSES));
        }

        ChangeOrder co = changeOrderRepository.findById(validId)
            .orElseThrow(() -> new ResourceNotFoundException("Change Order not found"));
        Project project = projectRepository.findById(co.getProjectId())
            .orElseThrow(() -> new ResourceNotFoundException("Project not found"));

        workspaceAccessHelper.assertWorkspaceAccess(user, project.getWorkspaceId(), "project");

        String method = request != null && request.getPaymentMethod() != null ? request.getPaymentMethod().trim() : "BANK_TRANSFER";
        String ref = request != null && request.getPaymentReference() != null ? request.getPaymentReference().trim() : "";

        co.setPaymentStatus(normalizedStatus);
        co.setPaymentMethod(method);
        co.setPaymentReference(ref);
        co.setPaidAt("PAID".equals(normalizedStatus) ? Instant.now() : null);
        if ((co.getInvoiceNumber() == null || co.getInvoiceNumber().isBlank()) && "PAID".equals(normalizedStatus)) {
            String code = project.getProjectCode() != null && !project.getProjectCode().isBlank() ? project.getProjectCode() : "AV";
            String suffix = co.getId().length() >= 5 ? co.getId().substring(co.getId().length() - 5).toUpperCase() : co.getId().toUpperCase();
            co.setInvoiceNumber("INV-" + code + "-" + suffix);
        }

        ChangeOrder saved = changeOrderRepository.save(co);
        realtimeService.emitToProject(project.getId(), "change_order", Map.of(
            "changeOrderId", saved.getId(),
            "paymentStatus", saved.getPaymentStatus()
        ));

        String workspaceId = project.getWorkspaceId() != null ? project.getWorkspaceId() : user.getWorkspaceId();
        activityLogRepository.save(ActivityLog.builder()
            .actorId(user.getId())
            .actorName(user.getName() != null ? user.getName() : "")
            .projectId(project.getId())
            .workspaceId(workspaceId)
            .action("CHANGE_ORDER_PAYMENT_UPDATED")
            .entityType("CHANGE_ORDER")
            .entityId(saved.getId())
            .metadata(Map.of(
                "paymentStatus", saved.getPaymentStatus(),
                "paymentMethod", saved.getPaymentMethod(),
                "paymentReference", saved.getPaymentReference()
            ))
            .build());

        return saved;
    }

    @Override
    public Map<String, Object> createStripeCheckoutSession(User user, String changeOrderId, String successUrl, String cancelUrl) {
        String secretKey = appProperties.getStripe().getSecretKey();
        if (secretKey == null || secretKey.isBlank()) {
            throw new NotImplementedException("Online Stripe checkout is not configured on this server (STRIPE_SECRET_KEY missing). Use manual invoice payment tracking instead.");
        }
        String validId = ObjectIdValidator.requireValid(changeOrderId, "Invalid change order ID format");

        ChangeOrder co = changeOrderRepository.findById(validId)
            .orElseThrow(() -> new ResourceNotFoundException("Change Order not found"));
        Project project = projectRepository.findById(co.getProjectId())
            .orElseThrow(() -> new ResourceNotFoundException("Project not found"));

        workspaceAccessHelper.assertWorkspaceAccess(user, project.getWorkspaceId(), "project");

        if (!"APPROVED".equals(co.getStatus())) {
            throw new BadRequestException("Change Order must be approved before initiating payment");
        }

        String primaryOrigin = appProperties.getPrimaryClientUrl();
        String resolvedSuccess = (successUrl != null && !successUrl.isBlank())
            ? successUrl
            : primaryOrigin + "/projects/" + project.getId() + "?payment=success";
        String resolvedCancel = (cancelUrl != null && !cancelUrl.isBlank())
            ? cancelUrl
            : primaryOrigin + "/projects/" + project.getId() + "?payment=cancelled";
        long amountMinor = Math.round((co.getAdditionalAmount() != null ? co.getAdditionalAmount() : 0.0) * 100);
        String currency = co.getCurrency() != null && !co.getCurrency().isBlank() ? co.getCurrency().toLowerCase() : "inr";

        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("mode", "payment");
        form.add("success_url", resolvedSuccess);
        form.add("cancel_url", resolvedCancel);
        form.add("line_items[0][price_data][currency]", currency);
        form.add("line_items[0][price_data][product_data][name]", project.getProjectCode() + " — " + co.getTitle());
        form.add("line_items[0][price_data][unit_amount]", String.valueOf(amountMinor));
        form.add("line_items[0][quantity]", "1");
        form.add("metadata[changeOrderId]", co.getId());
        form.add("metadata[projectId]", project.getId());

        try {
            ResponseEntity<String> response = RestClient.create()
                .post()
                .uri("https://api.stripe.com/v1/checkout/sessions")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + secretKey)
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(form)
                .retrieve()
                .toEntity(String.class);

            Map<String, Object> session = objectMapper.readValue(response.getBody(), new TypeReference<>() {});
            String sessionId = String.valueOf(session.get("id"));
            String checkoutUrl = String.valueOf(session.get("url"));

            co.setPaymentStatus("PENDING");
            co.setStripeSessionId(sessionId);
            changeOrderRepository.save(co);

            return Map.of("sessionId", sessionId, "checkoutUrl", checkoutUrl);
        } catch (HttpStatusCodeException ex) {
            String errMsg = "Stripe checkout initialization failed";
            try {
                Map<String, Object> errMap = objectMapper.readValue(ex.getResponseBodyAsString(), new TypeReference<>() {});
                if (errMap.get("error") instanceof Map<?, ?> e && e.get("message") != null) {
                    errMsg = String.valueOf(e.get("message"));
                }
            } catch (Exception ignored) {}
            throw new BadGatewayException(errMsg);
        } catch (Exception ex) {
            throw new BadGatewayException("Stripe checkout initialization failed: " + ex.getMessage());
        }
    }

    @Override
    @SuppressWarnings("unchecked")
    public Map<String, Object> handleStripeWebhook(byte[] rawBody, String signatureHeader) {
        String webhookSecret = appProperties.getStripe().getWebhookSecret();
        if (webhookSecret == null || webhookSecret.isBlank()) {
            throw new NotImplementedException("Stripe webhook secret is not configured");
        }
        if (rawBody == null || rawBody.length == 0 || signatureHeader == null || signatureHeader.isBlank()) {
            throw new BadRequestException("Missing webhook payload or Stripe-Signature header");
        }

        Map<String, String> parts = new HashMap<>();
        for (String pair : signatureHeader.split(",")) {
            String[] kv = pair.split("=", 2);
            if (kv.length == 2) {
                parts.put(kv[0].trim(), kv[1].trim());
            }
        }
        String timestamp = parts.get("t");
        String expectedSig = parts.get("v1");
        if (timestamp == null || timestamp.isBlank() || expectedSig == null || expectedSig.isBlank()) {
            throw new BadRequestException("Invalid Stripe-Signature header format");
        }

        String payloadString = new String(rawBody, StandardCharsets.UTF_8);
        String computedHex = computeHmacSha256Hex(webhookSecret, timestamp + "." + payloadString);
        byte[] computedBytes = computedHex.getBytes(StandardCharsets.UTF_8);
        byte[] expectedBytes = expectedSig.getBytes(StandardCharsets.UTF_8);

        if (!MessageDigest.isEqual(computedBytes, expectedBytes)) {
            throw new BadRequestException("Invalid Stripe webhook signature");
        }

        Map<String, Object> event;
        try {
            event = objectMapper.readValue(payloadString, new TypeReference<>() {});
        } catch (Exception ex) {
            throw new BadRequestException("Invalid webhook JSON payload");
        }

        String eventType = event.get("type") != null ? String.valueOf(event.get("type")) : "";
        if ("checkout.session.completed".equals(eventType)) {
            Object dataObj = event.get("data");
            if (dataObj instanceof Map<?, ?> dataMap && dataMap.get("object") instanceof Map<?, ?> sessionMap) {
                Object metaObj = sessionMap.get("metadata");
                if (metaObj instanceof Map<?, ?> metaMap && metaMap.get("changeOrderId") != null) {
                    String coId = String.valueOf(metaMap.get("changeOrderId"));
                    if (ObjectIdValidator.isValid(coId)) {
                        changeOrderRepository.findById(coId).ifPresent(co -> {
                            co.setPaymentStatus("PAID");
                            co.setPaymentMethod("STRIPE");
                            Object pi = sessionMap.get("payment_intent");
                            Object sid = sessionMap.get("id");
                            co.setPaymentReference(pi != null ? String.valueOf(pi) : (sid != null ? String.valueOf(sid) : ""));
                            co.setPaidAt(Instant.now());
                            changeOrderRepository.save(co);
                            realtimeService.emitToProject(co.getProjectId(), "change_order", Map.of(
                                "changeOrderId", co.getId(),
                                "paymentStatus", "PAID"
                            ));
                        });
                    }
                }
            }
        }

        return Map.of("received", true, "type", eventType);
    }

    private String computeHmacSha256Hex(String secret, String data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] raw = mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(raw.length * 2);
            for (byte b : raw) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to compute HMAC-SHA256", ex);
        }
    }
}
