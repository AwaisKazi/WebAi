package com.webai.service;

import com.webai.dto.ChatRequest;
import com.webai.model.ChatMessage;
import com.webai.model.LlmModels;
import com.webai.service.llm.LlmRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * Wraps user messages in a structured Claude Code-like prompt format.
 * Constructs provider-aware message lists:
 *   - Anthropic: system as top-level param, extended thinking
 *   - OpenAI/DeepSeek: system as first message role
 */
@Service
public class PromptWrappingService {

    private static final Logger log = LoggerFactory.getLogger(PromptWrappingService.class);

    private final int maxHistory;
    private String systemPrompt;
    private String videoTemplate;
    private String imageTemplate;

    public PromptWrappingService(
            @Value("${webai.session.max-history:50}") int maxHistory,
            @Value("${webai.prompt.system-file:prompts/system-core.txt}") String systemPromptPath,
            @Value("${webai.prompt.templates-dir:prompts/templates}") String templatesDir) {
        this.maxHistory = maxHistory;
        try {
            this.systemPrompt = loadResource(systemPromptPath);
            this.videoTemplate = loadResource(templatesDir + "/video-analysis.txt");
            this.imageTemplate = loadResource(templatesDir + "/image-analysis.txt");
            log.info("Loaded system prompt ({} chars), video template, image template",
                    systemPrompt.length());
        } catch (IOException e) {
            log.warn("Could not load prompt templates, using defaults: {}", e.getMessage());
            this.systemPrompt = "You are WebAI, an intelligent assistant.";
            this.videoTemplate = "Video analysis: {{TRANSCRIPT}}\nFrames: {{FRAME_DESCRIPTIONS}}\nUser: {{USER_MESSAGE}}";
            this.imageTemplate = "Image analysis — User: {{USER_MESSAGE}}";
        }
    }

    /**
     * Build a complete LlmRequest with wrapped messages.
     * This is the main entry point called by SseStreamingService.
     */
    public LlmRequest buildRequest(
            List<ChatMessage> history,
            ChatRequest chatRequest,
            String provider,
            MediaAttachmentContext mediaContext) {

        LlmRequest request = new LlmRequest();
        request.setModel(chatRequest.getModel());

        // ── System prompt (with context substitutions) ──
        String system = systemPrompt
                .replace("{{DATE}}", LocalDate.now().toString())
                .replace("{{HISTORY_LENGTH}}", String.valueOf(history != null ? history.size() : 0));
        request.setSystem(system);

        // ── Conversation history (trimmed) ──
        List<ChatMessage> messages = new ArrayList<>();
        if (history != null && !history.isEmpty()) {
            List<ChatMessage> trimmed = trimHistory(history);
            messages.addAll(trimmed);
        }

        // ── Current user message (possibly with media) ──
        ChatMessage userMessage;
        if (chatRequest.hasMedia() && mediaContext != null) {
            userMessage = buildMultimodalMessage(chatRequest, mediaContext);
        } else {
            userMessage = new ChatMessage("user", chatRequest.getMessage());
        }
        messages.add(userMessage);

        request.setMessages(messages);

        // ── Provider-specific configs ──
        if (LlmModels.PROVIDER_ANTHROPIC.equals(provider)) {
            request.setThinking(new LlmRequest.ThinkingConfig(true, 4000));
        }

        return request;
    }

    /**
     * Builds a multimodal user message incorporating media transcripts/descriptions.
     */
    private ChatMessage buildMultimodalMessage(ChatRequest chatRequest, MediaAttachmentContext ctx) {
        // If we have a video transcript + frames, use the video template
        if (ctx.transcript() != null && ctx.frameDescriptions() != null) {
            String content = videoTemplate
                    .replace("{{TRANSCRIPT}}", ctx.transcript())
                    .replace("{{FRAME_DESCRIPTIONS}}", String.join("\n", ctx.frameDescriptions()))
                    .replace("{{USER_MESSAGE}}",
                            chatRequest.getMessage() != null ? chatRequest.getMessage() : "Please analyze this video.");
            return new ChatMessage("user", content);
        }

        // If we have an image, build a multimodal content array
        if (ctx.imageBase64() != null && ctx.imageMediaType() != null) {
            List<ChatMessage.ContentPart> parts = new ArrayList<>();
            String userText = imageTemplate
                    .replace("{{USER_MESSAGE}}",
                            chatRequest.getMessage() != null ? chatRequest.getMessage() : "What do you see in this image?");
            parts.add(ChatMessage.ContentPart.text(userText));
            parts.add(ChatMessage.ContentPart.imageUrl(ctx.imageBase64(), ctx.imageMediaType(), "auto"));
            return new ChatMessage("user", parts);
        }

        // Fallback: just text
        return new ChatMessage("user", chatRequest.getMessage());
    }

    /**
     * Trim conversation history to the most recent N messages.
     */
    private List<ChatMessage> trimHistory(List<ChatMessage> history) {
        if (history.size() <= maxHistory) {
            return new ArrayList<>(history);
        }
        // Keep the most recent messages
        return new ArrayList<>(history.subList(history.size() - maxHistory, history.size()));
    }

    private String loadResource(String path) throws IOException {
        ClassPathResource resource = new ClassPathResource(path);
        return new String(resource.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
    }

    /**
     * Context from processed media files to be woven into the prompt.
     */
    public record MediaAttachmentContext(
            String transcript,              // audio/video transcript
            List<String> frameDescriptions, // video keyframe descriptions
            String imageBase64,             // base64-encoded image
            String imageMediaType           // e.g., "image/jpeg"
    ) {
        public static MediaAttachmentContext empty() {
            return new MediaAttachmentContext(null, null, null, null);
        }

        public static MediaAttachmentContext forVideo(String transcript, List<String> frames) {
            return new MediaAttachmentContext(transcript, frames, null, null);
        }

        public static MediaAttachmentContext forImage(String base64, String mediaType) {
            return new MediaAttachmentContext(null, null, base64, mediaType);
        }

        public static MediaAttachmentContext forAudio(String transcript) {
            return new MediaAttachmentContext(transcript, null, null, null);
        }
    }
}
