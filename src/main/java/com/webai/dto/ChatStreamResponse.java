package com.webai.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.Map;

@JsonInclude(JsonInclude.Include.NON_NULL)
public class ChatStreamResponse {
    private String type;    // "thinking", "content", "metadata", "done", "error"
    private String content; // delta text
    private String sessionId;
    private Map<String, Object> metadata;

    public ChatStreamResponse() {}

    public ChatStreamResponse(String type, String content, String sessionId) {
        this.type = type;
        this.content = content;
        this.sessionId = sessionId;
    }

    public ChatStreamResponse(String type, String content, String sessionId, Map<String, Object> metadata) {
        this.type = type;
        this.content = content;
        this.sessionId = sessionId;
        this.metadata = metadata;
    }

    // Static factory methods for common SSE events
    public static ChatStreamResponse thinking(String content, String sessionId) {
        return new ChatStreamResponse("thinking", content, sessionId);
    }

    public static ChatStreamResponse content(String content, String sessionId) {
        return new ChatStreamResponse("content", content, sessionId);
    }

    public static ChatStreamResponse done(String sessionId) {
        return new ChatStreamResponse("done", null, sessionId);
    }

    public static ChatStreamResponse error(String message, String sessionId) {
        return new ChatStreamResponse("error", message, sessionId);
    }

    public static ChatStreamResponse metadata(String sessionId, Map<String, Object> meta) {
        return new ChatStreamResponse("metadata", null, sessionId, meta);
    }

    public String getType() { return type; }
    public void setType(String type) { this.type = type; }

    public String getContent() { return content; }
    public void setContent(String content) { this.content = content; }

    public String getSessionId() { return sessionId; }
    public void setSessionId(String sessionId) { this.sessionId = sessionId; }

    public Map<String, Object> getMetadata() { return metadata; }
    public void setMetadata(Map<String, Object> metadata) { this.metadata = metadata; }
}
