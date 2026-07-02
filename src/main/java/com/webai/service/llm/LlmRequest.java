package com.webai.service.llm;

import com.webai.model.ChatMessage;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Normalized request object passed to LlmProvider implementations.
 * Providers translate this into their specific API format.
 */
public class LlmRequest {
    private String model;
    private String system;              // Anthropic: top-level system param; OpenAI/DeepSeek: converted to message
    private List<ChatMessage> messages; // Conversation history + current user message
    private int maxTokens = 4096;
    private double temperature = 0.7;
    private double topP = 0.95;
    private boolean stream = true;
    private ThinkingConfig thinking;    // Anthropic extended thinking
    private Map<String, Object> extra = new HashMap<>();

    public LlmRequest() {
        this.messages = new ArrayList<>();
    }

    public String getModel() { return model; }
    public void setModel(String model) { this.model = model; }

    public String getSystem() { return system; }
    public void setSystem(String system) { this.system = system; }

    public List<ChatMessage> getMessages() { return messages; }
    public void setMessages(List<ChatMessage> messages) { this.messages = messages; }

    public int getMaxTokens() { return maxTokens; }
    public void setMaxTokens(int maxTokens) { this.maxTokens = maxTokens; }

    public double getTemperature() { return temperature; }
    public void setTemperature(double temperature) { this.temperature = temperature; }

    public double getTopP() { return topP; }
    public void setTopP(double topP) { this.topP = topP; }

    public boolean isStream() { return stream; }
    public void setStream(boolean stream) { this.stream = stream; }

    public ThinkingConfig getThinking() { return thinking; }
    public void setThinking(ThinkingConfig thinking) { this.thinking = thinking; }

    public Map<String, Object> getExtra() { return extra; }
    public void setExtra(Map<String, Object> extra) { this.extra = extra; }

    public void addExtra(String key, Object value) {
        this.extra.put(key, value);
    }

    /**
     * Configuration for extended thinking (Anthropic-specific, ignored by other providers).
     */
    public static class ThinkingConfig {
        private boolean enabled;
        private int budgetTokens;

        public ThinkingConfig() {}

        public ThinkingConfig(boolean enabled, int budgetTokens) {
            this.enabled = enabled;
            this.budgetTokens = budgetTokens;
        }

        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }

        public int getBudgetTokens() { return budgetTokens; }
        public void setBudgetTokens(int budgetTokens) { this.budgetTokens = budgetTokens; }
    }
}
