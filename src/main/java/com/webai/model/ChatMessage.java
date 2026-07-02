package com.webai.model;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class ChatMessage {
    private String role; // "system", "user", "assistant"
    private Object content; // String for text, List<ContentPart> for multimodal
    private LocalDateTime timestamp;
    private Map<String, Object> metadata;

    public ChatMessage() {
        this.timestamp = LocalDateTime.now();
        this.metadata = new ConcurrentHashMap<>();
    }

    public ChatMessage(String role, String content) {
        this();
        this.role = role;
        this.content = content;
    }

    public ChatMessage(String role, List<ContentPart> contentParts) {
        this();
        this.role = role;
        this.content = contentParts;
    }

    public String getRole() { return role; }
    public void setRole(String role) { this.role = role; }

    public Object getContent() { return content; }
    public void setContent(Object content) { this.content = content; }

    public LocalDateTime getTimestamp() { return timestamp; }
    public void setTimestamp(LocalDateTime timestamp) { this.timestamp = timestamp; }

    public Map<String, Object> getMetadata() { return metadata; }
    public void setMetadata(Map<String, Object> metadata) { this.metadata = metadata; }

    /**
     * Get content as a plain text string. For multimodal messages with text parts,
     * concatenates all text parts.
     */
    public String getContentAsString() {
        if (content instanceof String s) {
            return s;
        }
        if (content instanceof List<?> parts) {
            StringBuilder sb = new StringBuilder();
            for (Object part : parts) {
                if (part instanceof ContentPart cp && "text".equals(cp.getType())) {
                    sb.append(cp.getText());
                }
            }
            return sb.toString();
        }
        return "";
    }

    // ---- ContentPart for multimodal messages ----

    public static class ContentPart {
        private String type; // "text", "image_url", "image"
        private String text;
        private ImageSource imageUrl; // OpenAI format
        private ImageSource source;   // Anthropic format

        public ContentPart() {}

        public static ContentPart text(String text) {
            ContentPart part = new ContentPart();
            part.type = "text";
            part.text = text;
            return part;
        }

        public static ContentPart imageUrl(String base64Data, String mediaType, String detail) {
            ContentPart part = new ContentPart();
            part.type = "image_url";
            part.imageUrl = new ImageSource("data:" + mediaType + ";base64," + base64Data, detail);
            return part;
        }

        public static ContentPart imageSource(String base64Data, String mediaType) {
            ContentPart part = new ContentPart();
            part.type = "image";
            part.source = new ImageSource(base64Data, mediaType, null);
            return part;
        }

        public String getType() { return type; }
        public void setType(String type) { this.type = type; }

        public String getText() { return text; }
        public void setText(String text) { this.text = text; }

        public ImageSource getImageUrl() { return imageUrl; }
        public void setImageUrl(ImageSource imageUrl) { this.imageUrl = imageUrl; }

        public ImageSource getSource() { return source; }
        public void setSource(ImageSource source) { this.source = source; }
    }

    public static class ImageSource {
        private String url;
        private String detail; // "auto", "low", "high" for OpenAI
        private String data;     // raw base64 for Anthropic
        private String media_type; // for Anthropic
        private String type;      // "base64" for Anthropic

        public ImageSource() {}

        public ImageSource(String url, String detail) {
            this.url = url;
            this.detail = detail;
        }

        public ImageSource(String data, String mediaType, String detail) {
            this.type = "base64";
            this.data = data;
            this.media_type = mediaType;
            this.detail = detail;
        }

        public String getUrl() { return url; }
        public void setUrl(String url) { this.url = url; }

        public String getDetail() { return detail; }
        public void setDetail(String detail) { this.detail = detail; }

        public String getData() { return data; }
        public void setData(String data) { this.data = data; }

        public String getMedia_type() { return media_type; }
        public void setMedia_type(String media_type) { this.media_type = media_type; }

        public String getType() { return type; }
        public void setType(String type) { this.type = type; }
    }
}
