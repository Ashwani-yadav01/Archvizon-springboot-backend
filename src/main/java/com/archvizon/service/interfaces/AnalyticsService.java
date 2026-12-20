package com.archvizon.service.interfaces;

import com.archvizon.security.UserPrincipal;

import java.util.List;
import java.util.Map;

public interface AnalyticsService {
    Map<String, Object> getOverviewMetrics(UserPrincipal principal);
    Map<String, Integer> getStatusDistribution(UserPrincipal principal);
    Map<String, Integer> getServiceDemand(UserPrincipal principal);
    List<Map<String, Object>> getArtistVelocity(UserPrincipal principal);
    Map<String, Object> getDeadlineRisks(UserPrincipal principal);
}
