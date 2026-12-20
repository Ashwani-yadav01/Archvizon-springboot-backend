package com.archvizon.util;

import com.archvizon.entity.ChangeOrder;
import com.archvizon.entity.Project;
import com.archvizon.entity.RevisionRequest;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class CommercialSummaryHelper {
    private CommercialSummaryHelper() {}

    public static Map<String, Object> computeCommercialSummary(
        Project project,
        List<RevisionRequest> revisions,
        List<ChangeOrder> changeOrders
    ) {
        Project.Agreement agreement = project != null ? project.getAgreement() : null;
        double originalPrice = agreement != null && agreement.getBudget() != null ? agreement.getBudget() : 0.0;
        String currency = agreement != null && agreement.getCurrency() != null && !agreement.getCurrency().isBlank()
            ? agreement.getCurrency()
            : "INR";
        int includedRevisionRounds = agreement != null && agreement.getIncludedRevisionRounds() != null
            ? agreement.getIncludedRevisionRounds()
            : 2;
        double extraCameraAnglePrice = agreement != null && agreement.getExtraCameraAnglePrice() != null
            ? agreement.getExtraCameraAnglePrice()
            : 0.0;

        List<RevisionRequest> safeRevisions = revisions != null ? revisions : List.of();
        List<ChangeOrder> safeChangeOrders = changeOrders != null ? changeOrders : List.of();

        Set<String> roundKeys = new HashSet<>();
        int includedCount = 0;
        int pendingCount = 0;
        int studioCorrectionCount = 0;
        int additionalWorkCount = 0;

        for (RevisionRequest rev : safeRevisions) {
            String assessment = rev.getAssessment() != null ? rev.getAssessment() : "PENDING";
            if ("STUDIO_CORRECTION".equals(assessment)) {
                studioCorrectionCount++;
                continue;
            }
            if ("ADDITIONAL_WORK".equals(assessment)) {
                additionalWorkCount++;
                continue;
            }
            if ("INCLUDED".equals(assessment)) {
                includedCount++;
            } else {
                pendingCount++;
            }

            String delivKey = rev.getDeliverableId() != null ? rev.getDeliverableId() : rev.getId();
            if (delivKey != null) {
                roundKeys.add(delivKey);
            }
        }

        int usedRevisionRounds = roundKeys.size();
        int remainingRevisionRounds = Math.max(0, includedRevisionRounds - usedRevisionRounds);

        double approvedAdditionalAmount = 0.0;
        double pendingAdditionalAmount = 0.0;
        int totalDeadlineImpactDays = 0;

        for (ChangeOrder co : safeChangeOrders) {
            double amt = co.getAdditionalAmount() != null ? co.getAdditionalAmount() : 0.0;
            if ("APPROVED".equals(co.getStatus())) {
                approvedAdditionalAmount += amt;
                totalDeadlineImpactDays += co.getDeadlineImpactDays() != null ? co.getDeadlineImpactDays() : 0;
            } else if ("AWAITING_APPROVAL".equals(co.getStatus())) {
                pendingAdditionalAmount += amt;
            }
        }

        double revisedPrice = originalPrice + approvedAdditionalAmount;

        Map<String, Object> counts = new LinkedHashMap<>();
        counts.put("included", includedCount);
        counts.put("pending", pendingCount);
        counts.put("studioCorrection", studioCorrectionCount);
        counts.put("additionalWork", additionalWorkCount);

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("currency", currency);
        summary.put("originalPrice", originalPrice);
        summary.put("approvedAdditionalAmount", approvedAdditionalAmount);
        summary.put("pendingAdditionalAmount", pendingAdditionalAmount);
        summary.put("revisedPrice", revisedPrice);
        summary.put("includedRevisionRounds", includedRevisionRounds);
        summary.put("usedRevisionRounds", usedRevisionRounds);
        summary.put("remainingRevisionRounds", remainingRevisionRounds);
        summary.put("extraCameraAnglePrice", extraCameraAnglePrice);
        summary.put("totalDeadlineImpactDays", totalDeadlineImpactDays);
        summary.put("counts", counts);
        return summary;
    }
}
