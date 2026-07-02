package com.webai.service;

import com.webai.model.ChatMessage;
import com.webai.model.ChatSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class ChatSessionService {

    private static final Logger log = LoggerFactory.getLogger(ChatSessionService.class);

    private final ConcurrentHashMap<String, ChatSession> sessions = new ConcurrentHashMap<>();
    private final int inactivityTimeoutMin;

    public ChatSessionService(
            @Value("${webai.session.inactivity-timeout-min:60}") int inactivityTimeoutMin) {
        this.inactivityTimeoutMin = inactivityTimeoutMin;
    }

    /**
     * Create a new chat session.
     */
    public ChatSession createSession(String model) {
        ChatSession session = new ChatSession(model);
        sessions.put(session.getId(), session);
        log.debug("Created session: {} (model: {})", session.getId(), model);
        return session;
    }

    /**
     * Get an existing session or throw.
     */
    public ChatSession getSession(String sessionId) {
        ChatSession session = sessions.get(sessionId);
        if (session == null) {
            throw new IllegalArgumentException("Session not found: " + sessionId);
        }
        return session;
    }

    /**
     * Add a message to a session's history.
     */
    public void addMessage(String sessionId, ChatMessage message) {
        ChatSession session = getSession(sessionId);
        session.addMessage(message);
    }

    /**
     * Get conversation history for a session.
     */
    public List<ChatMessage> getHistory(String sessionId) {
        return getSession(sessionId).getMessages();
    }

    /**
     * Delete a session.
     */
    public void deleteSession(String sessionId) {
        sessions.remove(sessionId);
        log.debug("Deleted session: {}", sessionId);
    }

    /**
     * List all sessions ordered by last activity (most recent first).
     */
    public List<ChatSession> getAllSessions() {
        return sessions.values().stream()
                .sorted(Comparator.comparing(ChatSession::getLastActivityAt).reversed())
                .toList();
    }

    /**
     * Try to start a stream on a session. Returns true if successful,
     * false if a stream is already active on this session.
     */
    public boolean tryStartStream(String sessionId) {
        return getSession(sessionId).tryStartStream();
    }

    /**
     * End the active stream on a session.
     */
    public void endStream(String sessionId) {
        getSession(sessionId).endStream();
    }

    /**
     * Clean up stale sessions every N minutes.
     */
    @Scheduled(fixedDelayString = "${webai.session.cleanup-interval-min:5}0000")
    public void cleanupStaleSessions() {
        LocalDateTime cutoff = LocalDateTime.now().minus(inactivityTimeoutMin, ChronoUnit.MINUTES);
        List<String> staleIds = sessions.entrySet().stream()
                .filter(e -> e.getValue().getLastActivityAt().isBefore(cutoff)
                        && !e.getValue().isActiveStream())
                .map(Map.Entry::getKey)
                .toList();

        staleIds.forEach(sessions::remove);
        if (!staleIds.isEmpty()) {
            log.info("Cleaned up {} stale sessions", staleIds.size());
        }
    }
}
