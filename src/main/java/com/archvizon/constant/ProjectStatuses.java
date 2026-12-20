package com.archvizon.constant;

import java.util.Collections;
import java.util.List;
import java.util.Map;

import static java.util.Map.entry;

public final class ProjectStatuses {
    private ProjectStatuses() {}

    public static final String DRAFT = "DRAFT";
    public static final String SUBMITTED = "SUBMITTED";
    public static final String UNDER_REVIEW = "UNDER_REVIEW";
    public static final String AWAITING_INFORMATION = "AWAITING_INFORMATION";
    public static final String ASSIGNED = "ASSIGNED";
    public static final String IN_PROGRESS = "IN_PROGRESS";
    public static final String INTERNAL_REVIEW = "INTERNAL_REVIEW";
    public static final String OWNER_REVIEW = "OWNER_REVIEW";
    public static final String REVISION_REQUESTED = "REVISION_REQUESTED";
    public static final String APPROVED = "APPROVED";
    public static final String COMPLETED = "COMPLETED";
    public static final String CANCELLED = "CANCELLED";

    public static final List<String> ALL_STATUSES = List.of(
        DRAFT,
        SUBMITTED,
        UNDER_REVIEW,
        AWAITING_INFORMATION,
        ASSIGNED,
        IN_PROGRESS,
        INTERNAL_REVIEW,
        OWNER_REVIEW,
        REVISION_REQUESTED,
        APPROVED,
        COMPLETED,
        CANCELLED
    );

    public static final Map<String, List<String>> ALLOWED_TRANSITIONS = Map.ofEntries(
        entry(DRAFT, List.of(SUBMITTED, CANCELLED)),
        entry(SUBMITTED, List.of(UNDER_REVIEW, AWAITING_INFORMATION, CANCELLED)),
        entry(UNDER_REVIEW, List.of(AWAITING_INFORMATION, ASSIGNED, CANCELLED)),
        entry(AWAITING_INFORMATION, List.of(SUBMITTED, UNDER_REVIEW, CANCELLED)),
        entry(ASSIGNED, List.of(IN_PROGRESS, CANCELLED)),
        entry(IN_PROGRESS, List.of(INTERNAL_REVIEW, OWNER_REVIEW, CANCELLED)),
        entry(INTERNAL_REVIEW, List.of(IN_PROGRESS, OWNER_REVIEW, CANCELLED)),
        entry(OWNER_REVIEW, List.of(REVISION_REQUESTED, APPROVED, CANCELLED)),
        entry(REVISION_REQUESTED, List.of(IN_PROGRESS, INTERNAL_REVIEW, CANCELLED)),
        entry(APPROVED, List.of(COMPLETED, CANCELLED)),
        entry(COMPLETED, Collections.emptyList()),
        entry(CANCELLED, Collections.emptyList())
    );

    public static boolean isValidTransition(String currentStatus, String nextStatus) {
        if (currentStatus == null || nextStatus == null) {
            return false;
        }
        List<String> allowed = ALLOWED_TRANSITIONS.get(currentStatus);
        return allowed != null && allowed.contains(nextStatus);
    }

    public static boolean isValidStatus(String status) {
        return status != null && ALL_STATUSES.contains(status);
    }

    public static boolean isTerminalStatus(String status) {
        return COMPLETED.equals(status) || CANCELLED.equals(status);
    }
}
