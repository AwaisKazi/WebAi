package com.webai.dto;

import java.util.ArrayList;
import java.util.List;

public class ChatRequest {
    private String sessionId;   // null = new session
    private String message;     // text input
    private String model;       // e.g., "deepseek-v4-flash"
    private List<MediaAttachment> media;
    private boolean stream = true;

    public String getSessionId() { return sessionId; }
    public void setSessionId(String sessionId) { this.sessionId = sessionId; }

    public String getMessage() { return message; }
    public void setMessage(String message) { this.message = message; }

    public String getModel() { return model; }
    public void setModel(String model) { this.model = model; }

    public List<MediaAttachment> getMedia() { return media; }
    public void setMedia(List<MediaAttachment> media) { this.media = media; }

    public boolean isStream() { return stream; }
    public void setStream(boolean stream) { this.stream = stream; }

    /**
     * Returns true if this request has any media attachments with file IDs.
     */
    public boolean hasMedia() {
        return media != null && !media.isEmpty()
                && media.stream().anyMatch(m -> m.getFileId() != null && !m.getFileId().isBlank());
    }

    /**
     * Build a list of non-empty media attachments.
     */
    public List<MediaAttachment> getActiveMedia() {
        if (media == null) return List.of();
        return media.stream()
                .filter(m -> m.getFileId() != null && !m.getFileId().isBlank())
                .toList();
    }

    public static class MediaAttachment {
        private String fileId;
        private String type; // "audio", "video", "image"
        private String description; // user-provided caption

        public String getFileId() { return fileId; }
        public void setFileId(String fileId) { this.fileId = fileId; }

        public String getType() { return type; }
        public void setType(String type) { this.type = type; }

        public String getDescription() { return description; }
        public void setDescription(String description) { this.description = description; }
    }
}
