package com.archvizon.util;

import com.archvizon.entity.Deliverable;
import com.archvizon.entity.Project;
import com.archvizon.entity.RevisionRequest;
import com.archvizon.exception.BadRequestException;
import com.archvizon.repository.RevisionRequestRepository;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
@RequiredArgsConstructor
public class RevisionHelper {

    private final RevisionRequestRepository revisionRequestRepository;
    private final ObjectMapper objectMapper;

    public record PinResolution(RevisionRequest.Pin normalizedPin, Integer pinNumber) {}

    public record RoundLimitResult(
        boolean exceededIncludedRounds,
        String assessment,
        double additionalCost,
        String assessmentReason
    ) {}

    public PinResolution resolveRevisionPin(String deliverableId, Object rawPin) {
        Map<String, Object> pinMap = null;
        if (rawPin instanceof Map<?, ?> map) {
            pinMap = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                if (entry.getKey() != null) {
                    pinMap.put(entry.getKey().toString(), entry.getValue());
                }
            }
        } else if (rawPin instanceof String str && StringUtils.hasText(str)) {
            try {
                pinMap = objectMapper.readValue(str, new TypeReference<>() {});
            } catch (Exception ignored) {
                pinMap = null;
            }
        }

        if (pinMap == null || pinMap.get("x") == null || pinMap.get("y") == null) {
            return new PinResolution(null, null);
        }

        double px;
        double py;
        try {
            px = Double.parseDouble(pinMap.get("x").toString());
            py = Double.parseDouble(pinMap.get("y").toString());
        } catch (NumberFormatException ex) {
            throw new BadRequestException("Pin coordinates (x, y) must be percentages between 0 and 100");
        }

        if (Double.isNaN(px) || Double.isNaN(py) || px < 0 || px > 100 || py < 0 || py > 100) {
            throw new BadRequestException("Pin coordinates (x, y) must be percentages between 0 and 100");
        }

        String label = pinMap.get("locationLabel") != null ? pinMap.get("locationLabel").toString().trim() : "";
        RevisionRequest.Pin normalized = RevisionRequest.Pin.builder()
            .x(Math.round(px * 100.0) / 100.0)
            .y(Math.round(py * 100.0) / 100.0)
            .locationLabel(label)
            .build();

        long existingPinCount = revisionRequestRepository.countByDeliverableIdAndPinXNotNull(deliverableId);
        return new PinResolution(normalized, (int) existingPinCount + 1);
    }

    public static List<Deliverable> getLatestDeliverablePerTrack(List<Deliverable> deliverables) {
        if (deliverables == null || deliverables.isEmpty()) {
            return List.of();
        }
        Map<String, Deliverable> trackMap = new LinkedHashMap<>();
        for (int i = 0; i < deliverables.size(); i++) {
            Deliverable doc = deliverables.get(i);
            String trackKey = StringUtils.hasText(doc.getParentDeliverableId())
                ? doc.getParentDeliverableId()
                : (StringUtils.hasText(doc.getId()) ? doc.getId() : "__idx_" + i);
            Deliverable existing = trackMap.get(trackKey);
            int docVersion = doc.getVersion() != null ? doc.getVersion() : 1;
            int existingVersion = existing != null && existing.getVersion() != null ? existing.getVersion() : -1;

            if (existing == null || docVersion > existingVersion) {
                trackMap.put(trackKey, doc);
            } else if (docVersion == existingVersion && doc.getCreatedAt() != null && existing.getCreatedAt() != null) {
                if (doc.getCreatedAt().isAfter(existing.getCreatedAt())) {
                    trackMap.put(trackKey, doc);
                }
            }
        }
        return new ArrayList<>(trackMap.values());
    }

    public static String normalizeChangeOrderDecision(String decision) {
        if (decision == null) return null;
        String upper = decision.trim().toUpperCase();
        if ("APPROVE".equals(upper) || "APPROVED".equals(upper)) return "APPROVED";
        if ("REJECT".equals(upper) || "REJECTED".equals(upper) || "DECLINE".equals(upper) || "DECLINED".equals(upper)) {
            return "REJECTED";
        }
        return null;
    }

    public RoundLimitResult evaluateRevisionRoundLimit(Project project, String deliverableId) {
        if (project == null || project.getAgreement() == null || project.getAgreement().getIncludedRevisionRounds() == null) {
            return new RoundLimitResult(false, "PENDING", 0.0, "");
        }

        List<RevisionRequest> existingRevisions;
        try {
            existingRevisions = revisionRequestRepository.findByProjectId(project.getId());
        } catch (Exception ex) {
            existingRevisions = List.of();
        }
        if (existingRevisions == null) {
            existingRevisions = List.of();
        }

        Map<String, Object> summary = CommercialSummaryHelper.computeCommercialSummary(project, existingRevisions, List.of());
        int includedRounds = ((Number) summary.get("includedRevisionRounds")).intValue();
        int usedRounds = ((Number) summary.get("usedRevisionRounds")).intValue();

        boolean alreadyUsedSameDeliverable = existingRevisions.stream().anyMatch(rev -> {
            String revDeliv = rev.getDeliverableId() != null ? rev.getDeliverableId() : "";
            String assess = rev.getAssessment() != null ? rev.getAssessment() : "PENDING";
            return revDeliv.equals(deliverableId)
                && !"STUDIO_CORRECTION".equals(assess)
                && !"ADDITIONAL_WORK".equals(assess);
        });

        boolean exceeded = !alreadyUsedSameDeliverable && includedRounds >= 0 && usedRounds >= includedRounds;
        if (!exceeded) {
            return new RoundLimitResult(false, "PENDING", 0.0, "");
        }

        double extraCost = project.getAgreement().getExtraCameraAnglePrice() != null
            ? project.getAgreement().getExtraCameraAnglePrice()
            : 0.0;
        return new RoundLimitResult(
            true,
            "ADDITIONAL_WORK",
            extraCost,
            "Included revision rounds limit (" + includedRounds + ") reached; automatically classified as Additional Work."
        );
    }
}
