package com.archvizon.controller;

import com.archvizon.entity.User;
import com.archvizon.exception.ResourceNotFoundException;
import com.archvizon.repository.UserRepository;
import com.archvizon.security.UserPrincipal;
import com.archvizon.service.interfaces.ProjectService;
import com.archvizon.service.interfaces.RealtimeService;
import com.archvizon.util.ObjectIdValidator;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@RequestMapping("/api/v1/events")
@RequiredArgsConstructor
public class EventController {

    private final RealtimeService realtimeService;
    private final ProjectService projectService;
    private final UserRepository userRepository;

    @GetMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public ResponseEntity<SseEmitter> streamEvents(
        @AuthenticationPrincipal UserPrincipal principal,
        @RequestParam(value = "projectId", required = false) String projectId
    ) {
        User user = userRepository.findById(principal.getId())
            .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        String validProjectId = null;
        if (projectId != null && !projectId.isBlank()) {
            validProjectId = ObjectIdValidator.requireValid(projectId.trim(), "Invalid projectId query parameter");
            projectService.getProjectById(user, validProjectId);
        }

        SseEmitter emitter = realtimeService.subscribeUserAndProject(user.getId(), validProjectId);
        return ResponseEntity.ok()
            .header(HttpHeaders.CACHE_CONTROL, "no-cache, no-transform")
            .header("X-Accel-Buffering", "no")
            .body(emitter);
    }
}
