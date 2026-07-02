package com.webai.controller;

import com.webai.dto.ChatRequest;
import com.webai.model.ChatMessage;
import com.webai.model.ChatSession;
import com.webai.model.LlmModels;
import com.webai.service.ChatSessionService;
import com.webai.service.PromptWrappingService;
import com.webai.service.SseStreamingService;
import com.webai.service.llm.LlmProviderFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.*;

@RestController
@RequestMapping("/api")
public class ChatController {

    private static final Logger log = LoggerFactory.getLogger(ChatController.class);

    private final ChatSessionService sessionService;
    private final SseStreamingService streamingService;
    private final LlmProviderFactory providerFactory;

    public ChatController(
            ChatSessionService sessionService,
            SseStreamingService streamingService,
            LlmProviderFactory providerFactory) {
        this.sessionService = sessionService;
        this.streamingService = streamingService;
        this.providerFactory = providerFactory;
    }

    /**
     * POST /api/chat/stream
     * Send a message and receive an SSE stream of the response.
     * Events: thinking, content, metadata, done, error
     */
    @PostMapping(value = "/chat/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter chatStream(@RequestBody ChatRequest request) {
        // Validate
        if (request.getMessage() == null && !request.hasMedia()) {
            throw new IllegalArgumentException("Message or media is required");
        }

        String model = resolveModel(request.getModel());
        request.setModel(model);

        // Create or retrieve session
        ChatSession session;
        if (request.getSessionId() != null && !request.getSessionId().isBlank()) {
            session = sessionService.getSession(request.getSessionId());
            session.setModel(model);
        } else {
            session = sessionService.createSession(model);
        }

        // Check concurrent stream
        if (!sessionService.tryStartStream(session.getId())) {
            throw new IllegalStateException("A stream is already active on this session. Cancel it first.");
        }

        // Save user message to history
        if (request.getMessage() != null && !request.getMessage().isBlank()) {
            sessionService.addMessage(session.getId(),
                    new ChatMessage("user", request.getMessage()));
        }

        // For now, no media context (will be populated in Phase 5)
        PromptWrappingService.MediaAttachmentContext mediaContext =
                PromptWrappingService.MediaAttachmentContext.empty();

        log.info("Chat stream request: session={}, model={}, message={}",
                session.getId(), model,
                request.getMessage() != null ? request.getMessage().substring(0, Math.min(50, request.getMessage().length())) : "[media]");

        return streamingService.startStream(session, request, mediaContext);
    }

    /**
     * GET /api/sessions — list all sessions
     */
    @GetMapping("/sessions")
    public ResponseEntity<List<Map<String, Object>>> listSessions() {
        List<Map<String, Object>> sessions = sessionService.getAllSessions().stream()
                .map(s -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("id", s.getId());
                    m.put("title", s.getTitle() != null ? s.getTitle() : "New Chat");
                    m.put("model", s.getModel());
                    m.put("messageCount", s.getMessageCount());
                    m.put("createdAt", s.getCreatedAt().toString());
                    m.put("lastActivityAt", s.getLastActivityAt().toString());
                    m.put("isStreaming", s.isActiveStream());
                    return m;
                })
                .toList();
        return ResponseEntity.ok(sessions);
    }

    /**
     * DELETE /api/sessions/{id} — delete a session
     */
    @DeleteMapping("/sessions/{id}")
    public ResponseEntity<Void> deleteSession(@PathVariable String id) {
        sessionService.deleteSession(id);
        return ResponseEntity.noContent().build();
    }

    /**
     * POST /api/chat/stop/{sessionId} — stop an active stream
     */
    @PostMapping("/chat/stop/{sessionId}")
    public ResponseEntity<Map<String, String>> stopStream(@PathVariable String sessionId) {
        ChatSession session = sessionService.getSession(sessionId);
        if (session.isActiveStream()) {
            session.endStream();
            return ResponseEntity.ok(Map.of("status", "stopped"));
        }
        return ResponseEntity.ok(Map.of("status", "no_active_stream"));
    }

    /**
     * GET /api/models — list all available models (from configured providers)
     */
    @GetMapping("/models")
    public ResponseEntity<List<Map<String, Object>>> listModels() {
        List<Map<String, Object>> models = new ArrayList<>();

        for (var provider : providerFactory.getAvailableProviders()) {
            for (String model : provider.getSupportedModels()) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", model);
                m.put("provider", provider.getProviderName());
                m.put("vision", provider.supportsVision());
                models.add(m);
            }
        }

        return ResponseEntity.ok(models);
    }

    private String resolveModel(String model) {
        if (model != null && !model.isBlank()) {
            // Validate the model exists
            try {
                providerFactory.getProvider(model);
                return model;
            } catch (Exception e) {
                log.warn("Unknown model '{}', using default", model);
            }
        }
        return providerFactory.getDefaultProvider().getDefaultModel();
    }
}
