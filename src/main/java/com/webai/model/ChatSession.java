package com.webai.model;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

public class ChatSession {
    private String id;
    private String title;
    private String model;
    private List<ChatMessage> messages;
    private LocalDateTime createdAt;
    private LocalDateTime lastActivityAt;
    private AtomicBoolean activeStream;

    public ChatSession() {
        this.id = UUID.randomUUID().toString();
        this.messages = new ArrayList<>();
        this.createdAt = LocalDateTime.now();
        this.lastActivityAt = LocalDateTime.now();
        this.activeStream = new AtomicBoolean(false);
    }

    public ChatSession(String model) {
        this();
        this.model = model;
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }

    public String getModel() { return model; }
    public void setModel(String model) { this.model = model; }

    public List<ChatMessage> getMessages() { return messages; }
    public void setMessages(List<ChatMessage> messages) { this.messages = messages; }

    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }

    public LocalDateTime getLastActivityAt() { return lastActivityAt; }
    public void setLastActivityAt(LocalDateTime lastActivityAt) { this.lastActivityAt = lastActivityAt; }

    public boolean isActiveStream() { return activeStream.get(); }
    public boolean tryStartStream() { return activeStream.compareAndSet(false, true); }
    public void endStream() { activeStream.set(false); }

    public void addMessage(ChatMessage message) {
        this.messages.add(message);
        this.lastActivityAt = LocalDateTime.now();
        // Auto-title from first user message
        if (this.title == null && "user".equals(message.getRole())) {
            String content = message.getContentAsString();
            this.title = content.length() > 50 ? content.substring(0, 50) + "..." : content;
        }
    }

    public int getMessageCount() {
        return messages.size();
    }
}
