package com.archvizon.service.impl;

import com.archvizon.config.AppProperties;
import com.archvizon.entity.EmailOutbox;
import com.archvizon.repository.EmailOutboxRepository;
import com.archvizon.service.interfaces.EmailService;
import jakarta.mail.internet.MimeMessage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.HtmlUtils;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;

@Slf4j
@Service
@RequiredArgsConstructor
public class EmailServiceImpl implements EmailService {

    private final AppProperties appProperties;
    private final EmailOutboxRepository emailOutboxRepository;
    private final Environment environment;

    private final RestClient restClient = RestClient.create();

    @Override
    public boolean isSmtpConfigured() {
        AppProperties.Email email = appProperties.getEmail();
        return StringUtils.hasText(email.getHost())
            && StringUtils.hasText(email.getUser())
            && StringUtils.hasText(email.getPass());
    }

    @Override
    public boolean isBrevoApiConfigured() {
        return StringUtils.hasText(appProperties.getEmail().getBrevoApiKey());
    }

    @Override
    public boolean isConfigured() {
        return isSmtpConfigured() || isBrevoApiConfigured();
    }

    @Scheduled(fixedDelay = 60000)
    public void scheduledOutboxRetry() {
        if (environment.acceptsProfiles(Profiles.of("test"))) {
            return;
        }
        try {
            processOutbox(20);
        } catch (Exception ignored) {
        }
    }

    @Override
    public Map<String, Object> sendEmail(String to, String subject, String text, String html) {
        if (!StringUtils.hasText(to) || !StringUtils.hasText(subject)) {
            return Map.of("sent", false, "reason", "missing_recipient_or_subject");
        }

        if (!isConfigured()) {
            if (!environment.acceptsProfiles(Profiles.of("test"))) {
                log.info("[EmailService] SMTP not configured. Would send to={} subject=\"{}\"", to, subject);
            }
            return Map.of("sent", false, "simulated", true, "to", to, "subject", subject);
        }

        try {
            return dispatchTransport(to, subject, text, html);
        } catch (Exception ex) {
            log.error("[EmailService] Failed to send email to {}: {}", to, ex.getMessage());
            boolean queued = false;
            try {
                emailOutboxRepository.save(EmailOutbox.builder()
                    .to(to.trim().toLowerCase())
                    .subject(subject)
                    .text(text != null ? text : "")
                    .html(html != null ? html : "")
                    .status("PENDING")
                    .attempts(1)
                    .maxAttempts(5)
                    .nextRetryAt(Instant.now().plus(60, ChronoUnit.SECONDS))
                    .lastError(ex.getMessage() != null ? ex.getMessage() : "Send failed")
                    .build());
                queued = true;
            } catch (Exception ignored) {
                queued = false;
            }
            Map<String, Object> errMap = new LinkedHashMap<>();
            errMap.put("sent", false);
            errMap.put("queued", queued);
            errMap.put("error", ex.getMessage());
            return errMap;
        }
    }

    private Map<String, Object> dispatchTransport(String to, String subject, String text, String html) throws Exception {
        if (isBrevoApiConfigured()) {
            try {
                return sendViaBrevoApi(to, subject, text, html);
            } catch (Exception apiError) {
                if (isSmtpConfigured()) {
                    return sendViaSmtp(to, subject, text, html);
                }
                throw apiError;
            }
        }
        if (isSmtpConfigured()) {
            return sendViaSmtp(to, subject, text, html);
        }
        throw new IllegalStateException("No email transport configured");
    }

    private Map<String, Object> sendViaBrevoApi(String to, String subject, String text, String html) {
        AppProperties.Email email = appProperties.getEmail();
        String senderEmail = StringUtils.hasText(email.getFrom()) ? email.getFrom() : "noreply@archvizon.com";
        String senderName = StringUtils.hasText(email.getFromName()) ? email.getFromName() : "Archvizon";

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("sender", Map.of("name", senderName, "email", senderEmail));
        payload.put("to", List.of(Map.of("email", to)));
        payload.put("subject", subject);
        if (StringUtils.hasText(html)) payload.put("htmlContent", html);
        if (StringUtils.hasText(text)) payload.put("textContent", text);

        Map<String, Object> resp = restClient.post()
            .uri("https://api.brevo.com/v3/smtp/email")
            .header("accept", "application/json")
            .header("api-key", email.getBrevoApiKey())
            .contentType(MediaType.APPLICATION_JSON)
            .body(payload)
            .retrieve()
            .body(new ParameterizedTypeReference<>() {});

        String messageId = resp != null && resp.get("messageId") != null ? resp.get("messageId").toString() : "brevo-sent";
        return Map.of("sent", true, "provider", "brevo-api", "messageId", messageId, "to", to);
    }

    private Map<String, Object> sendViaSmtp(String to, String subject, String text, String html) throws Exception {
        AppProperties.Email email = appProperties.getEmail();
        JavaMailSenderImpl mailSender = new JavaMailSenderImpl();
        mailSender.setHost(email.getHost());
        mailSender.setPort(email.getPort() > 0 ? email.getPort() : 587);
        mailSender.setUsername(email.getUser());
        mailSender.setPassword(email.getPass());

        Properties props = mailSender.getJavaMailProperties();
        props.put("mail.smtp.auth", "true");
        if (email.getPort() == 465) {
            props.put("mail.smtp.ssl.enable", "true");
        } else {
            props.put("mail.smtp.starttls.enable", "true");
        }

        MimeMessage message = mailSender.createMimeMessage();
        MimeMessageHelper helper = new MimeMessageHelper(message, true, StandardCharsets.UTF_8.name());
        String fromEmail = StringUtils.hasText(email.getFrom()) ? email.getFrom() : "noreply@archvizon.com";
        if (StringUtils.hasText(email.getFromName())) {
            helper.setFrom(fromEmail, email.getFromName());
        } else {
            helper.setFrom(fromEmail);
        }
        helper.setTo(to);
        helper.setSubject(subject);
        if (StringUtils.hasText(html)) {
            helper.setText(text != null ? text : "", html);
        } else {
            helper.setText(text != null ? text : "", false);
        }
        mailSender.send(message);

        String messageId = message.getMessageID() != null ? message.getMessageID() : "smtp-sent";
        return Map.of("sent", true, "provider", "smtp", "messageId", messageId, "to", to);
    }

    @Override
    public Map<String, Object> processOutbox(int limit) {
        if (!isConfigured()) {
            return Map.of("processed", 0, "sent", 0, "failed", 0);
        }
        List<EmailOutbox> due = emailOutboxRepository.findByStatusAndNextRetryAtLessThanEqualOrderByNextRetryAtAsc(
            "PENDING",
            Instant.now(),
            PageRequest.of(0, Math.max(1, limit))
        );

        int sent = 0;
        int failed = 0;
        for (EmailOutbox item : due) {
            try {
                dispatchTransport(item.getTo(), item.getSubject(), item.getText(), item.getHtml());
                item.setStatus("SENT");
                item.setSentAt(Instant.now());
                emailOutboxRepository.save(item);
                sent++;
            } catch (Exception ex) {
                int attempts = (item.getAttempts() != null ? item.getAttempts() : 1) + 1;
                int maxAttempts = item.getMaxAttempts() != null ? item.getMaxAttempts() : 5;
                item.setAttempts(attempts);
                item.setLastError(ex.getMessage() != null ? ex.getMessage() : "Retry failed");
                if (attempts >= maxAttempts) {
                    item.setStatus("FAILED");
                    failed++;
                } else {
                    long backoffMs = Math.min(3600000L, (long) (60000L * Math.pow(2, attempts - 1)));
                    item.setNextRetryAt(Instant.now().plusMillis(backoffMs));
                }
                emailOutboxRepository.save(item);
            }
        }
        return Map.of("processed", due.size(), "sent", sent, "failed", failed);
    }

    @Override
    public Map<String, Object> sendVerificationEmail(String to, String name, String verificationToken) {
        String displayName = StringUtils.hasText(name) ? name : "User";
        String verifyUrl = appProperties.getPrimaryClientUrl() + "/login?verifyToken="
            + URLEncoder.encode(verificationToken != null ? verificationToken : "", StandardCharsets.UTF_8);

        String subject = "Archvizon — Verify Your Email Address";
        String text = String.join("\n",
            "Hello " + displayName + ",",
            "",
            "Please verify your email address for your Archvizon account.",
            "Verification link: " + verifyUrl,
            "Verification code: " + verificationToken
        );

        String html = """
            <div style="font-family: Arial, sans-serif; max-width: 600px; margin: 0 auto; color: #0f172a;">
              <h2 style="color: #0284c7;">Verify Your Archvizon Email</h2>
              <p>Hello %s,</p>
              <p>Click below to verify your email address:</p>
              <p style="margin: 20px 0;">
                <a href="%s" style="background: #0284c7; color: #ffffff; padding: 10px 18px; border-radius: 6px; text-decoration: none;">Verify Email</a>
              </p>
              <p style="font-size: 12px; color: #475569;">Or use verification code: <code>%s</code></p>
            </div>
            """.formatted(esc(displayName), sanitizeHref(verifyUrl), esc(verificationToken));

        return sendEmail(to, subject, text, html);
    }

    @Override
    public Map<String, Object> sendClientInviteEmail(
        String to, String clientName, String studioName, String projectName, String projectCode, String inviteUrl, String inviteToken
    ) {
        String safeClient = StringUtils.hasText(clientName) ? clientName : "Client";
        String safeStudio = StringUtils.hasText(studioName) ? studioName : "Visualization Studio";

        String subject = (StringUtils.hasText(studioName) ? studioName : "Archvizon")
            + ": You've been invited to collaborate on " + projectName;
        String text = String.join("\n",
            "Hello " + safeClient + ",",
            "",
            (StringUtils.hasText(studioName) ? studioName : "A visualization studio")
                + " has invited you to create a client portal login for \"" + projectName + "\" (" + projectCode + ").",
            "Accept invite: " + inviteUrl,
            "Invite code: " + inviteToken
        );

        String html = """
            <div style="font-family: Arial, sans-serif; max-width: 600px; margin: 0 auto; color: #0f172a;">
              <h2 style="color: #0284c7;">%s — Client Project Access</h2>
              <p>Hello %s,</p>
              <p>You have been invited to access <strong>%s</strong> (<code>%s</code>) with a dedicated client account.</p>
              <p style="margin: 20px 0;">
                <a href="%s" style="background: #0284c7; color: #ffffff; padding: 10px 18px; border-radius: 6px; text-decoration: none;">Accept Project Invitation</a>
              </p>
              <p style="font-size: 12px; color: #475569;">Invite token: <code>%s</code></p>
            </div>
            """.formatted(esc(safeStudio), esc(safeClient), esc(projectName), esc(projectCode), sanitizeHref(inviteUrl), esc(inviteToken));

        return sendEmail(to, subject, text, html);
    }

    @Override
    public Map<String, Object> sendReviewLinkEmail(
        String to, String clientName, String studioName, String projectName, String projectCode, String reviewUrl, String customMessage
    ) {
        String safeStudio = StringUtils.hasText(studioName) ? studioName : "Your Visualization Studio";
        String safeClient = StringUtils.hasText(clientName) ? clientName : "Client";
        String msg = customMessage != null ? customMessage : "";

        String subject = safeStudio + ": Client Review Portal Ready — " + projectName + " (" + projectCode + ")";
        String text = String.join("\n",
            "Hello " + safeClient + ",",
            "",
            safeStudio + " has shared a private client review link for \"" + projectName + "\" (" + projectCode + ").",
            !msg.isBlank() ? "\nNote from studio: " + msg + "\n" : "",
            "Open your review portal here (no login required): " + reviewUrl,
            "",
            "You can view render versions, drop numbered revision pins on images, review change orders, and approve final deliverables."
        );

        String customBlock = !msg.isBlank()
            ? "<p style=\"padding: 12px; background: #f1f5f9; border-left: 3px solid #0284c7;\">" + esc(msg) + "</p>"
            : "";

        String html = """
            <div style="font-family: Arial, sans-serif; max-width: 600px; margin: 0 auto; color: #0f172a;">
              <h2 style="color: #0284c7;">%s — Client Review Portal</h2>
              <p>Hello %s,</p>
              <p>Your visualization deliverables for <strong>%s</strong> (<code>%s</code>) are ready for review.</p>
              %s
              <p style="margin: 24px 0;">
                <a href="%s" style="background: #0284c7; color: #ffffff; padding: 12px 20px; border-radius: 8px; text-decoration: none; font-weight: bold;">
                  Open Client Review Portal
                </a>
              </p>
              <p style="font-size: 12px; color: #475569;">Direct link: %s</p>
            </div>
            """.formatted(esc(safeStudio), esc(safeClient), esc(projectName), esc(projectCode), customBlock, sanitizeHref(reviewUrl), esc(reviewUrl));

        return sendEmail(to, subject, text, html);
    }

    @Override
    public Map<String, Object> sendChangeOrderCreatedEmail(
        String to, String clientName, String projectName, String title, String currency,
        double originalPrice, double additionalAmount, double revisedPrice, String reviewUrl
    ) {
        String safeClient = StringUtils.hasText(clientName) ? clientName : "Client";
        String subject = "Change Order Awaiting Approval: " + title + " (" + projectName + ")";
        String text = String.join("\n",
            "Hello " + safeClient + ",",
            "",
            "A new Additional Work Proposal (Change Order) has been issued for \"" + projectName + "\": " + title,
            "Original Price: " + currency + " " + originalPrice,
            "Additional Work: +" + currency + " " + additionalAmount,
            "Revised Total: " + currency + " " + revisedPrice,
            StringUtils.hasText(reviewUrl) ? "\nReview and Approve/Decline here: " + reviewUrl : ""
        );

        String linkBlock = StringUtils.hasText(reviewUrl)
            ? "<p><a href=\"" + sanitizeHref(reviewUrl) + "\" style=\"background: #0284c7; color: #fff; padding: 10px 18px; border-radius: 6px; text-decoration: none;\">Review Proposal</a></p>"
            : "";

        String html = """
            <div style="font-family: Arial, sans-serif; max-width: 600px; margin: 0 auto; color: #0f172a;">
              <h2 style="color: #d97706;">Additional Work Proposal (Change Order)</h2>
              <p>Hello %s,</p>
              <p>A Change Order for <strong>%s</strong> requires your decision before work begins:</p>
              <table style="width: 100%%; border-collapse: collapse; margin: 16px 0;">
                <tr><td style="padding: 8px; border-bottom: 1px solid #e2e8f0;"><strong>Proposal</strong></td><td style="padding: 8px; border-bottom: 1px solid #e2e8f0;">%s</td></tr>
                <tr><td style="padding: 8px; border-bottom: 1px solid #e2e8f0;">Original Price</td><td style="padding: 8px; border-bottom: 1px solid #e2e8f0;">%s %s</td></tr>
                <tr><td style="padding: 8px; border-bottom: 1px solid #e2e8f0;">Additional Work</td><td style="padding: 8px; border-bottom: 1px solid #e2e8f0; color: #d97706;">+%s %s</td></tr>
                <tr><td style="padding: 8px;"><strong>Revised Total</strong></td><td style="padding: 8px; color: #059669;"><strong>%s %s</strong></td></tr>
              </table>
              %s
            </div>
            """.formatted(
                esc(safeClient), esc(projectName), esc(title),
                esc(currency), esc(originalPrice),
                esc(currency), esc(additionalAmount),
                esc(currency), esc(revisedPrice),
                linkBlock
            );

        return sendEmail(to, subject, text, html);
    }

    @Override
    public Map<String, Object> sendChangeOrderDecisionEmail(
        String to, String recipientName, String projectName, String title, String decision,
        String respondedByName, String currency, double revisedPrice
    ) {
        String safeRecipient = StringUtils.hasText(recipientName) ? recipientName : "Studio Team";
        String safeResponder = StringUtils.hasText(respondedByName) ? respondedByName : "The client";

        String subject = "Change Order " + decision + ": " + title + " (" + projectName + ")";
        String text = String.join("\n",
            "Hello " + safeRecipient + ",",
            "",
            safeResponder + " has " + decision + " the Change Order \"" + title + "\" for \"" + projectName + "\".",
            "Revised Project Total: " + currency + " " + revisedPrice
        );

        String html = """
            <div style="font-family: Arial, sans-serif; max-width: 600px; margin: 0 auto; color: #0f172a;">
              <h2>Change Order %s</h2>
              <p>Hello %s,</p>
              <p><strong>%s</strong> has marked the Change Order <strong>%s</strong> on <strong>%s</strong> as <strong>%s</strong>.</p>
              <p>Revised Project Total: <strong>%s %s</strong></p>
            </div>
            """.formatted(
                esc(decision), esc(safeRecipient), esc(safeResponder),
                esc(title), esc(projectName), esc(decision),
                esc(currency), esc(revisedPrice)
            );

        return sendEmail(to, subject, text, html);
    }

    @Override
    public Map<String, Object> sendPasswordResetEmail(String to, String name, String resetUrl, String resetToken) {
        String safeName = StringUtils.hasText(name) ? name : "User";
        String subject = "Archvizon — Password Reset Request";
        String text = String.join("\n",
            "Hello " + safeName + ",",
            "",
            "We received a request to reset your Archvizon password.",
            "Reset password here: " + resetUrl,
            StringUtils.hasText(resetToken) ? "Reset token: " + resetToken : "",
            "",
            "This link expires in 1 hour. If you did not request this, you can safely ignore this email."
        );

        String tokenBox = StringUtils.hasText(resetToken)
            ? "<p style=\"padding: 10px; background: #f1f5f9; border-left: 3px solid #0284c7; font-family: monospace; font-size: 12px; word-break: break-all;\">Reset code: " + esc(resetToken) + "</p>"
            : "";

        String html = """
            <div style="font-family: Arial, sans-serif; max-width: 600px; margin: 0 auto; color: #0f172a;">
              <h2 style="color: #0284c7;">Archvizon Password Reset</h2>
              <p>Hello %s,</p>
              <p>We received a request to reset your Archvizon account password. This link expires in 1 hour.</p>
              <p style="margin: 20px 0;">
                <a href="%s" style="background: #0284c7; color: #ffffff; padding: 12px 20px; border-radius: 8px; text-decoration: none; font-weight: bold;">
                  Reset Password
                </a>
              </p>
              <p style="font-size: 12px; color: #475569; word-break: break-all;">Direct link: %s</p>
              %s
              <p style="font-size: 12px; color: #475569;">If you did not request a password reset, please ignore this email.</p>
            </div>
            """.formatted(esc(safeName), sanitizeHref(resetUrl), esc(resetUrl), tokenBox);

        return sendEmail(to, subject, text, html);
    }

    @Override
    public Map<String, Object> sendRevisionSubmittedToPmEmail(
        String to, String pmName, String clientName, String clientEmail, String projectName,
        String projectCode, String deliverableTitle, int version, String description, String pinLabel, boolean viaReviewLink
    ) {
        String safePm = StringUtils.hasText(pmName) ? pmName : "Project Manager";
        String safeClient = StringUtils.hasText(clientName) ? clientName : "Client";
        String safeTitle = StringUtils.hasText(deliverableTitle) ? deliverableTitle : "Render";

        String subject = "New Revision Request Pending Scope Review: " + projectName + " (" + projectCode + ")";
        String text = String.join("\n",
            "Hello " + safePm + ",",
            "",
            safeClient + (StringUtils.hasText(clientEmail) ? " (" + clientEmail + ")" : "")
                + " submitted a revision request" + (viaReviewLink ? " via the Client Review Portal" : "")
                + " on \"" + projectName + "\" (" + projectCode + ").",
            "Deliverable: " + safeTitle + " (v" + Math.max(1, version) + ")",
            StringUtils.hasText(pinLabel) ? "Pinned Area: " + pinLabel : "",
            "Feedback: \"" + description + "\"",
            "",
            "Action Required: Please review and classify this request (Included, Studio Correction, or Additional Work) before assigning it to the artist."
        );

        String emailPart = StringUtils.hasText(clientEmail) ? " (&lt;" + esc(clientEmail) + "&gt;)" : "";
        String pinRow = StringUtils.hasText(pinLabel)
            ? "<tr><td style=\"padding: 6px; border-bottom: 1px solid #e2e8f0;\"><strong>Pinned Area</strong></td><td style=\"padding: 6px; border-bottom: 1px solid #e2e8f0;\">" + esc(pinLabel) + "</td></tr>"
            : "";

        String html = """
            <div style="font-family: Arial, sans-serif; max-width: 600px; margin: 0 auto; color: #0f172a;">
              <h2 style="color: #d97706;">Client Revision Request — PM Review Required</h2>
              <p>Hello %s,</p>
              <p><strong>%s</strong>%s submitted a revision request%s.</p>
              <table style="width: 100%%; border-collapse: collapse; margin: 14px 0;">
                <tr><td style="padding: 6px; border-bottom: 1px solid #e2e8f0;"><strong>Project</strong></td><td style="padding: 6px; border-bottom: 1px solid #e2e8f0;">%s (%s)</td></tr>
                <tr><td style="padding: 6px; border-bottom: 1px solid #e2e8f0;"><strong>Deliverable</strong></td><td style="padding: 6px; border-bottom: 1px solid #e2e8f0;">%s (v%s)</td></tr>
                %s
              </table>
              <p style="padding: 12px; background: #fffbeb; border-left: 3px solid #d97706;">%s</p>
              <p style="font-size: 12px; color: #475569;">Please log in to your Archvizon studio workspace to assess scope before releasing it to the visualization artist.</p>
            </div>
            """.formatted(
                esc(safePm), esc(safeClient), emailPart,
                viaReviewLink ? " via the Client Review Portal" : "",
                esc(projectName), esc(projectCode), esc(safeTitle), Math.max(1, version),
                pinRow, esc(description)
            );

        return sendEmail(to, subject, text, html);
    }

    private String esc(Object value) {
        return value == null ? "" : HtmlUtils.htmlEscape(value.toString());
    }

    private String sanitizeHref(String url) {
        String raw = url != null ? url.trim() : "";
        if (raw.matches("(?i)^https?://.*")) {
            return HtmlUtils.htmlEscape(raw);
        }
        return "#";
    }
}
