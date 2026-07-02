package com.webai.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.webai.dto.ChatRequest;
import com.webai.dto.ChatStreamResponse;
import com.webai.model.ChatMessage;
import com.webai.model.ChatSession;
import com.webai.model.LlmModels;
import com.webai.service.llm.LlmProvider;
import com.webai.service.llm.LlmProviderFactory;
import com.webai.service.llm.LlmRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.Map;

@Service
public class SseStreamingService {

    private static final Logger log = LoggerFactory.getLogger(SseStreamingService.class);

    private final LlmProviderFactory providerFactory;
    private final ChatSessionService sessionService;
    private final PromptWrappingService promptWrappingService;
    private final ObjectMapper objectMapper;

    public SseStreamingService(
            LlmProviderFactory providerFactory,
            ChatSessionService sessionService,
            PromptWrappingService promptWrappingService,
            ObjectMapper objectMapper) {
        this.providerFactory = providerFactory;
        this.sessionService = sessionService;
        this.promptWrappingService = promptWrappingService;
        this.objectMapper = objectMapper;
    }

    /**
     * Start a streaming chat completion. Returns an SseEmitter immediately.
     * The actual LLM call happens in an @Async thread.
     */
    public SseEmitter startStream(ChatSession session, ChatRequest request,
                                   PromptWrappingService.MediaAttachmentContext mediaContext) {

        String sessionId = session.getId();
        long timeoutMs = 300_000L; // 5 minutes

        SseEmitter emitter = new SseEmitter(timeoutMs);

        // Register callbacks on the emitter
        emitter.onCompletion(() -> {
            sessionService.endStream(sessionId);
            log.debug("SSE completed for session {}", sessionId);
        });
        emitter.onTimeout(() -> {
            sessionService.endStream(sessionId);
            log.debug("SSE timed out for session {}", sessionId);
        });
        emitter.onError(ex -> {
            sessionService.endStream(sessionId);
            log.warn("SSE error for session {}: {}", sessionId, ex.getMessage());
        });

        // Launch the async stream task
        asyncStreamTask(session, request, mediaContext, emitter);

        return emitter;
    }

    @Async("streamTaskExecutor")
    public void asyncStreamTask(
            ChatSession session,
            ChatRequest request,
            PromptWrappingService.MediaAttachmentContext mediaContext,
            SseEmitter emitter) {

        String sessionId = session.getId();
        StringBuilder fullResponse = new StringBuilder();

        try {
            // Determine provider from model
            String model = request.getModel();
            String provider = LlmModels.getProvider(model);
            LlmProvider llmProvider = providerFactory.getProvider(model);

            log.info("Starting stream for session {}: model={}, provider={}",
                    sessionId, model, llmProvider.getProviderName());

            // Build the wrapped request
            LlmRequest llmRequest = promptWrappingService.buildRequest(
                    session.getMessages(), request, provider, mediaContext);

            // Stream from the LLM provider
            llmProvider.streamChatCompletion(
                    llmRequest,
                    // ── onThinking ──
                    thinking -> sendEvent(emitter, "thinking",
                            ChatStreamResponse.thinking(thinking, sessionId)),
                    // ── onContent ──
                    content -> {
                        fullResponse.append(content);
                        sendEvent(emitter, "content",
                                ChatStreamResponse.content(content, sessionId));
                    },
                    // ── onMetadata ──
                    (name, value) -> {
                        sendEvent(emitter, "metadata",
                                ChatStreamResponse.metadata(sessionId,
                                        Map.of(name, value, "model", model)));
                    },
                    // ── onComplete ──
                    () -> {
                        // Save assistant message to history
                        if (!fullResponse.isEmpty()) {
                            ChatMessage assistantMsg = new ChatMessage("assistant", fullResponse.toString());
                            sessionService.addMessage(sessionId, assistantMsg);
                        }
                        sendEvent(emitter, "done", ChatStreamResponse.done(sessionId));
                        emitter.complete();
                        log.info("Stream completed for session {}: {} chars",
                                sessionId, fullResponse.length());
                    },
                    // ── onError ──
                    error -> {
                        log.error("Stream error for session {}: {}", sessionId, error.getMessage());
                        sendEvent(emitter, "error",
                                ChatStreamResponse.error(error.getMessage(), sessionId));
                        emitter.completeWithError(error);
                    }
            );

        } catch (Exception e) {
            log.error("Fatal error in stream for session {}", sessionId, e);
            sendEvent(emitter, "error",
                    ChatStreamResponse.error("Internal error: " + e.getMessage(), sessionId));
            emitter.completeWithError(e);
        }
    }

    private void sendEvent(SseEmitter emitter, String eventName, ChatStreamResponse response) {
        try {
            String data = objectMapper.writeValueAsString(response);
            emitter.send(SseEmitter.event()
                    .name(eventName)
                    .data(data, MediaType.APPLICATION_JSON));
        } catch (Exception e) {
            log.debug("Failed to send SSE event {}: {}", eventName, e.getMessage());
        }
    }
}
