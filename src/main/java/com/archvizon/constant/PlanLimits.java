package com.archvizon.constant;

import java.util.Map;

public final class PlanLimits {
    private PlanLimits() {}

    public record Limits(long maxProjects, long maxMembers, long maxStorageBytes) {
        public boolean hasProjectLimit() {
            return maxProjects != Long.MAX_VALUE;
        }

        public boolean hasMemberLimit() {
            return maxMembers != Long.MAX_VALUE;
        }

        public boolean hasStorageLimit() {
            return maxStorageBytes != Long.MAX_VALUE;
        }
    }

    public static final Map<String, Limits> PLAN_LIMITS = Map.of(
        "FREE", new Limits(5L, 5L, 500L * 1024L * 1024L),
        "STARTER", new Limits(25L, 15L, 5L * 1024L * 1024L * 1024L),
        "PRO", new Limits(100L, 50L, 25L * 1024L * 1024L * 1024L),
        "ENTERPRISE", new Limits(Long.MAX_VALUE, Long.MAX_VALUE, Long.MAX_VALUE)
    );

    public static Limits getLimitsForPlan(String plan) {
        if (plan == null || plan.isBlank()) {
            return PLAN_LIMITS.get("FREE");
        }
        return PLAN_LIMITS.getOrDefault(plan.trim().toUpperCase(), PLAN_LIMITS.get("FREE"));
    }
}
