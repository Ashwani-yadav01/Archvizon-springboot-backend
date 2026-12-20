package com.archvizon.service.impl;

import com.archvizon.service.interfaces.RealtimeService;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

@Slf4j
@Service
@RequiredArgsConstructor
public class RealtimeServiceImpl implements RealtimeService {

    private final ObjectMapper objectMapper;
    private final ConcurrentHashMap<String, CopyOnWriteArrayList<SseEmitter>> channels = new ConcurrentHashMap<>();

    @Override
    public SseEmitter subscribeUserAndProject(String userId, String projectId) {
        SseEmitter emitter = new SseEmitter(0L);
        String userChannel = StringUtils.hasText(userId) ? "user:" + userId : null;
        String projectChannel = StringUtils.hasText(projectId) ? "project:" + projectId : null;

        if (userChannel != null) {
            channels.computeIfAbsent(userChannel, k -> new CopyOnWriteArrayList<>()).add(emitter);
        }
        if (projectChannel != null) {
            channels.computeIfAbsent(projectChannel, k -> new CopyOnWriteArrayList<>()).add(emitter);
        }

        Runnable cleanup = () -> {
            if (userChannel != null) removeEmitter(userChannel, emitter);
            if (projectChannel != null) removeEmitter(projectChannel, emitter);
        };
        emitter.onCompletion(cleanup);
        emitter.onTimeout(cleanup);
        emitter.onError(ex -> cleanup.run());

        try {
            emitter.send(SseEmitter.event().comment("connected"));
        } catch (IOException ex) {
            cleanup.run();
        }
        return emitter;
    }

    @Override
    public SseEmitter subscribeProject(String projectId) {
        return subscribeUserAndProject(null, projectId);
    }

    @Override
    public void emitToUser(String userId, String event, Map<String, Object> data) {
        if (!StringUtils.hasText(userId)) return;
        emit("user:" + userId, event, data);
    }

    @Override
    public void emitToProject(String projectId, String event, Map<String, Object> data) {
        if (!StringUtils.hasText(projectId)) return;
        emit("project:" + projectId, event, data);
    }

    private void emit(String channel, String event, Map<String, Object> data) {
        List<SseEmitter> list = channels.get(channel);
        if (list == null || list.isEmpty()) return;

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("event", event);
        payload.put("data", data != null ? data : Map.of());
        payload.put("timestamp", Instant.now().toString());

        String json;
        try {
            json = objectMapper.writeValueAsString(payload);
        } catch (Exception ex) {
            return;
        }

        for (SseEmitter emitter : list) {
            try {
                emitter.send(SseEmitter.event().name(event).data(json));
            } catch (Exception ex) {
                removeEmitter(channel, emitter);
            }
        }
    }

    @Scheduled(fixedRate = 25000)
    public void sendHeartbeats() {
        for (Map.Entry<String, CopyOnWriteArrayList<SseEmitter>> entry : channels.entrySet()) {
            for (SseEmitter emitter : entry.getValue()) {
                try {
                    emitter.send(SseEmitter.event().comment("ping"));
                } catch (Exception ex) {
                    removeEmitter(entry.getKey(), emitter);
                }
            }
        }
    }

    private void removeEmitter(String channel, SseEmitter emitter) {
        CopyOnWriteArrayList<SseEmitter> list = channels.get(channel);
        if (list != null) {
            list.remove(emitter);
            if (list.isEmpty()) {
                channels.remove(channel, list);
            }
        }
    }
}
