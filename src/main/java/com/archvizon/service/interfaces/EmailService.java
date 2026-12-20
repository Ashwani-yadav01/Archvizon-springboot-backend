package com.archvizon.service.interfaces;

import java.util.Map;

public interface EmailService {

    boolean isSmtpConfigured();

    boolean isBrevoApiConfigured();

    boolean isConfigured();

    Map<String, Object> sendEmail(String to, String subject, String text, String html);

    Map<String, Object> processOutbox(int limit);

    Map<String, Object> sendVerificationEmail(String to, String name, String verificationToken);

    Map<String, Object> sendClientInviteEmail(
        String to,
        String clientName,
        String studioName,
        String projectName,
        String projectCode,
        String inviteUrl,
        String inviteToken
    );

    Map<String, Object> sendReviewLinkEmail(
        String to,
        String clientName,
        String studioName,
        String projectName,
        String projectCode,
        String reviewUrl,
        String customMessage
    );

    Map<String, Object> sendChangeOrderCreatedEmail(
        String to,
        String clientName,
        String projectName,
        String title,
        String currency,
        double originalPrice,
        double additionalAmount,
        double revisedPrice,
        String reviewUrl
    );

    Map<String, Object> sendChangeOrderDecisionEmail(
        String to,
        String recipientName,
        String projectName,
        String title,
        String decision,
        String respondedByName,
        String currency,
        double revisedPrice
    );

    Map<String, Object> sendPasswordResetEmail(String to, String name, String resetUrl, String resetToken);

    Map<String, Object> sendRevisionSubmittedToPmEmail(
        String to,
        String pmName,
        String clientName,
        String clientEmail,
        String projectName,
        String projectCode,
        String deliverableTitle,
        int version,
        String description,
        String pinLabel,
        boolean viaReviewLink
    );
}
