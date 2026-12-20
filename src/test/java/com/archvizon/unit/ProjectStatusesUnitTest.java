package com.archvizon.unit;

import com.archvizon.constant.ProjectStatuses;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

@Tag("unit")
class ProjectStatusesUnitTest {

    @Test
    @DisplayName("Should validate correct status transitions")
    void testValidTransitions() {
        assertTrue(ProjectStatuses.isValidTransition(ProjectStatuses.DRAFT, ProjectStatuses.SUBMITTED));
        assertTrue(ProjectStatuses.isValidTransition(ProjectStatuses.SUBMITTED, ProjectStatuses.UNDER_REVIEW));
        assertTrue(ProjectStatuses.isValidTransition(ProjectStatuses.UNDER_REVIEW, ProjectStatuses.AWAITING_INFORMATION));
        assertTrue(ProjectStatuses.isValidTransition(ProjectStatuses.AWAITING_INFORMATION, ProjectStatuses.UNDER_REVIEW));
        assertTrue(ProjectStatuses.isValidTransition(ProjectStatuses.UNDER_REVIEW, ProjectStatuses.ASSIGNED));
        assertTrue(ProjectStatuses.isValidTransition(ProjectStatuses.ASSIGNED, ProjectStatuses.IN_PROGRESS));
        assertTrue(ProjectStatuses.isValidTransition(ProjectStatuses.IN_PROGRESS, ProjectStatuses.INTERNAL_REVIEW));
        assertTrue(ProjectStatuses.isValidTransition(ProjectStatuses.INTERNAL_REVIEW, ProjectStatuses.OWNER_REVIEW));
        assertTrue(ProjectStatuses.isValidTransition(ProjectStatuses.OWNER_REVIEW, ProjectStatuses.REVISION_REQUESTED));
        assertTrue(ProjectStatuses.isValidTransition(ProjectStatuses.REVISION_REQUESTED, ProjectStatuses.IN_PROGRESS));
        assertTrue(ProjectStatuses.isValidTransition(ProjectStatuses.OWNER_REVIEW, ProjectStatuses.APPROVED));
        assertTrue(ProjectStatuses.isValidTransition(ProjectStatuses.APPROVED, ProjectStatuses.COMPLETED));
    }

    @Test
    @DisplayName("Should reject illegal status transitions")
    void testInvalidTransitions() {
        assertFalse(ProjectStatuses.isValidTransition(ProjectStatuses.DRAFT, ProjectStatuses.COMPLETED));
        assertFalse(ProjectStatuses.isValidTransition(ProjectStatuses.SUBMITTED, ProjectStatuses.APPROVED));
        assertFalse(ProjectStatuses.isValidTransition(ProjectStatuses.COMPLETED, ProjectStatuses.IN_PROGRESS));
        assertFalse(ProjectStatuses.isValidTransition(ProjectStatuses.CANCELLED, ProjectStatuses.IN_PROGRESS));
    }

    @Test
    @DisplayName("Should recognize terminal statuses")
    void testTerminalStatuses() {
        assertTrue(ProjectStatuses.isTerminalStatus(ProjectStatuses.COMPLETED));
        assertTrue(ProjectStatuses.isTerminalStatus(ProjectStatuses.CANCELLED));
        assertFalse(ProjectStatuses.isTerminalStatus(ProjectStatuses.IN_PROGRESS));
        assertFalse(ProjectStatuses.isTerminalStatus(ProjectStatuses.DRAFT));
    }

    @Test
    @DisplayName("Should validate status strings")
    void testIsValidStatus() {
        assertTrue(ProjectStatuses.isValidStatus("DRAFT"));
        assertTrue(ProjectStatuses.isValidStatus("OWNER_REVIEW"));
        assertTrue(ProjectStatuses.isValidStatus("COMPLETED"));
        assertFalse(ProjectStatuses.isValidStatus("CLIENT_REVIEW"));
        assertFalse(ProjectStatuses.isValidStatus("UNKNOWN_STATUS"));
        assertFalse(ProjectStatuses.isValidStatus(null));
    }
}
