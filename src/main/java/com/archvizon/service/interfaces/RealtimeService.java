package com.archvizon.service.interfaces;

import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.Map;

public interface RealtimeService {

    SseEmitter subscribeUserAndProject(String userId, String projectId);

    SseEmitter subscribeProject(String projectId);

    void emitToUser(String userId, String event, Map<String, Object> data);

    void emitToProject(String projectId, String event, Map<String, Object> data);
}
