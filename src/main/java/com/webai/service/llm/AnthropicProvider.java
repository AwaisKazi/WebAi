package com.webai.service.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.webai.model.ChatMessage;
import com.webai.model.LlmModels;
import com.webai.service.ApiKeyStore;
import okhttp3.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.IOException;
import java.util.*;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

@Component
public class AnthropicProvider implements LlmProvider {

    private static final Logger log = LoggerFactory.getLogger(AnthropicProvider.class);

    private final OkHttpClient client;
    private final ObjectMapper objectMapper;
    private final ApiKeyStore apiKeyStore;

    private final String baseUrl;
    private final String apiVersion;
    private final String defaultModel;
    private final int maxTokens;
    private final boolean thinkingEnabled;
    private final int thinkingBudgetTokens;

    public AnthropicProvider(
            OkHttpClient client,
            ObjectMapper objectMapper,
            ApiKeyStore apiKeyStore,
            @Value("${webai.anthropic.base-url:https://api.anthropic.com}") String baseUrl,
            @Value("${webai.anthropic.api-version:2023-06-01}") String apiVersion,
            @Value("${webai.anthropic.default-model:claude-sonnet-4-6}") String defaultModel,
            @Value("${webai.anthropic.max-tokens:4096}") int maxTokens,
            @Value("${webai.anthropic.thinking.enabled:true}") boolean thinkingEnabled,
            @Value("${webai.anthropic.thinking.budget-tokens:4000}") int thinkingBudgetTokens,
            @Value("${webai.anthropic.api-key:}") String apiKey) {
        this.client = client;
        this.objectMapper = objectMapper;
        this.apiKeyStore = apiKeyStore;
        this.baseUrl = baseUrl;
        this.apiVersion = apiVersion;
        this.defaultModel = defaultModel;
        this.maxTokens = maxTokens;
        this.thinkingEnabled = thinkingEnabled;
        this.thinkingBudgetTokens = thinkingBudgetTokens;
    }

    @Override
    public String getProviderName() {
        return LlmModels.PROVIDER_ANTHROPIC;
    }

    @Override
    public List<String> getSupportedModels() {
        return LlmModels.ANTHROPIC_MODELS;
    }

    @Override
    public String getDefaultModel() {
        return defaultModel;
    }

    @Override
    public boolean supportsVision() {
        return true; // Claude models support native image input
    }

    // ── Streaming ──

    @Override
    public void streamChatCompletion(
            LlmRequest request,
            Consumer<String> onThinking,
            Consumer<String> onContent,
            BiConsumer<String, Object> onMetadata,
            Runnable onComplete,
            Consumer<Throwable> onError) {

        String apiKey = getApiKey();

        try {
            Map<String, Object> body = buildRequestBody(request, true);
            String json = objectMapper.writeValueAsString(body);

            log.debug("Anthropic request: {}", json);

            Request httpRequest = new Request.Builder()
                    .url(baseUrl + "/v1/messages")
                    .header("x-api-key", apiKey)
                    .header("anthropic-version", apiVersion)
                    .header("Content-Type", "application/json")
                    .header("Accept", "text/event-stream")
                    .post(RequestBody.create(json, MediaType.parse("application/json")))
                    .build();

            client.newCall(httpRequest).enqueue(new Callback() {
                @Override
                public void onResponse(Call call, Response response) {
                    try (ResponseBody responseBody = response.body()) {
                        if (!response.isSuccessful()) {
                            String errorBody = responseBody != null ? responseBody.string() : "Unknown error";
                            onError.accept(new IOException("Anthropic API error " + response.code() + ": " + errorBody));
                            return;
                        }
                        if (responseBody == null) {
                            onError.accept(new IOException("Empty response body"));
                            return;
                        }
                        BufferedReader reader = new BufferedReader(responseBody.charStream());
                        String line;
                        while ((line = reader.readLine()) != null) {
                            if (line.startsWith("data: ")) {
                                String data = line.substring(6).trim();
                                parseAnthropicSse(data, onThinking, onContent, onMetadata, onComplete);
                            }
                        }
                        onComplete.run();
                    } catch (IOException e) {
                        log.error("Error reading Anthropic stream", e);
                        onError.accept(e);
                    }
                }

                @Override
                public void onFailure(Call call, IOException e) {
                    if (!call.isCanceled()) {
                        log.error("Anthropic API call failed", e);
                        onError.accept(e);
                    }
                }
            });

        } catch (Exception e) {
            log.error("Failed to start Anthropic stream", e);
            onError.accept(e);
        }
    }

    // ── Non-streaming (for setup verification) ──

    @Override
    public String complete(LlmRequest request) throws Exception {
        String apiKey = getApiKey();
        request.setStream(false);

        Map<String, Object> body = buildRequestBody(request, false);
        String json = objectMapper.writeValueAsString(body);

        Request httpRequest = new Request.Builder()
                .url(baseUrl + "/v1/messages")
                .header("x-api-key", apiKey)
                .header("anthropic-version", apiVersion)
                .header("Content-Type", "application/json")
                .post(RequestBody.create(json, MediaType.parse("application/json")))
                .build();

        try (Response response = client.newCall(httpRequest).execute()) {
            if (!response.isSuccessful()) {
                String errorBody = response.body() != null ? response.body().string() : "";
                throw new IOException("Anthropic API error " + response.code() + ": " + errorBody);
            }
            String responseBody = response.body().string();
            JsonNode root = objectMapper.readTree(responseBody);

            // Anthropic response: content is an array of blocks
            JsonNode content = root.path("content");
            if (content.isArray()) {
                StringBuilder sb = new StringBuilder();
                for (JsonNode block : content) {
                    if ("text".equals(block.path("type").asText())) {
                        sb.append(block.path("text").asText());
                    }
                }
                return sb.toString();
            }
            return content.asText();
        }
    }

    // ── Private helpers ──

    private String getApiKey() {
        return apiKeyStore.getKey(LlmModels.PROVIDER_ANTHROPIC)
                .orElseThrow(() -> new IllegalStateException("Anthropic API key not configured"));
    }

    private Map<String, Object> buildRequestBody(LlmRequest request, boolean stream) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", request.getModel() != null ? request.getModel() : defaultModel);
        body.put("max_tokens", request.getMaxTokens() > 0 ? request.getMaxTokens() : maxTokens);
        body.put("stream", stream);

        // System prompt as top-level parameter (NOT in messages array)
        if (request.getSystem() != null && !request.getSystem().isBlank()) {
            body.put("system", request.getSystem());
        }

        // Temperature and top_p (top_k is also Anthropic-specific)
        body.put("temperature", request.getTemperature());
        body.put("top_p", request.getTopP());

        // Extended thinking (if enabled in config and not overridden by request)
        LlmRequest.ThinkingConfig thinking = request.getThinking();
        if (thinking != null && thinking.isEnabled()) {
            body.put("thinking", Map.of(
                    "type", "enabled",
                    "budget_tokens", thinking.getBudgetTokens()
            ));
        } else if (thinkingEnabled) {
            body.put("thinking", Map.of(
                    "type", "enabled",
                    "budget_tokens", thinkingBudgetTokens
            ));
        }

        // Build messages (Anthropic format)
        List<Map<String, Object>> messages = new ArrayList<>();
        for (ChatMessage msg : request.getMessages()) {
            messages.add(convertToAnthropicMessage(msg));
        }
        body.put("messages", messages);

        return body;
    }

    /**
     * Convert our ChatMessage to Anthropic's message format.
     * Handles both text-only and multimodal (text + image) content.
     */
    private Map<String, Object> convertToAnthropicMessage(ChatMessage msg) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("role", msg.getRole());

        if (msg.getContent() instanceof String s) {
            // Simple text message → array of one text block
            m.put("content", List.of(Map.of("type", "text", "text", s)));
        } else if (msg.getContent() instanceof List<?> parts) {
            // Multimodal: convert OpenAI format content parts to Anthropic format
            List<Map<String, Object>> anthropicParts = new ArrayList<>();
            for (Object part : parts) {
                if (part instanceof ChatMessage.ContentPart cp) {
                    if ("text".equals(cp.getType()) && cp.getText() != null) {
                        anthropicParts.add(Map.of("type", "text", "text", cp.getText()));
                    } else if (("image_url".equals(cp.getType()) && cp.getImageUrl() != null)
                            || ("image".equals(cp.getType()) && cp.getSource() != null)) {
                        // Convert to Anthropic image format
                        ChatMessage.ImageSource src = cp.getType().equals("image")
                                ? cp.getSource() : cp.getImageUrl();
                        if (src != null) {
                            String mediaType = src.getMedia_type() != null ? src.getMedia_type() : "image/jpeg";
                            String data = extractBase64(src);
                            if (data != null) {
                                anthropicParts.add(Map.of(
                                        "type", "image",
                                        "source", Map.of(
                                                "type", "base64",
                                                "media_type", mediaType,
                                                "data", data
                                        )
                                ));
                            }
                        }
                    }
                }
            }
            m.put("content", anthropicParts);
        } else {
            m.put("content", List.of(Map.of("type", "text", "text", msg.getContentAsString())));
        }

        return m;
    }

    private String extractBase64(ChatMessage.ImageSource src) {
        if (src.getData() != null) return src.getData();
        if (src.getUrl() != null && src.getUrl().startsWith("data:")) {
            // Parse data:image/jpeg;base64,xxx
            int commaIdx = src.getUrl().indexOf(',');
            if (commaIdx > 0) {
                return src.getUrl().substring(commaIdx + 1);
            }
        }
        return null;
    }

    /**
     * Parse Anthropic SSE events and normalize to our callback format.
     *
     * Anthropic SSE event types:
     *   event: message_start      → metadata (model, usage)
     *   event: content_block_start → if thinking: start thinking; if text: start text block
     *   event: content_block_delta → thinking_delta or text_delta
     *   event: content_block_stop  → block ended
     *   event: message_delta       → stop_reason, usage
     *   event: message_stop        → stream complete
     *   event: ping                → heartbeat
     */
    private void parseAnthropicSse(
            String data,
            Consumer<String> onThinking,
            Consumer<String> onContent,
            BiConsumer<String, Object> onMetadata,
            Runnable onComplete) {

        try {
            JsonNode root = objectMapper.readTree(data);
            String eventType = root.path("type").asText();

            switch (eventType) {
                case "message_start" -> {
                    JsonNode message = root.path("message");
                    if (!message.isMissingNode()) {
                        Map<String, Object> meta = new LinkedHashMap<>();
                        meta.put("model", message.path("model").asText());
                        meta.put("id", message.path("id").asText());
                        JsonNode usage = message.path("usage");
                        if (!usage.isMissingNode()) {
                            meta.put("input_tokens", usage.path("input_tokens").asInt());
                        }
                        onMetadata.accept("message_start", meta);
                    }
                }

                case "content_block_start" -> {
                    JsonNode contentBlock = root.path("content_block");
                    String blockType = contentBlock.path("type").asText();
                    if ("thinking".equals(blockType)) {
                        String thinking = contentBlock.path("thinking").asText("");
                        if (!thinking.isEmpty()) {
                            onThinking.accept(thinking);
                        }
                    }
                }

                case "content_block_delta" -> {
                    JsonNode delta = root.path("delta");
                    String deltaType = delta.path("type").asText();
                    if ("thinking_delta".equals(deltaType)) {
                        String thinking = delta.path("thinking").asText("");
                        if (!thinking.isEmpty()) {
                            onThinking.accept(thinking);
                        }
                    } else if ("text_delta".equals(deltaType)) {
                        String text = delta.path("text").asText("");
                        if (!text.isEmpty()) {
                            onContent.accept(text);
                        }
                    }
                }

                case "message_delta" -> {
                    JsonNode delta = root.path("delta");
                    Map<String, Object> meta = new LinkedHashMap<>();
                    if (delta.has("stop_reason")) {
                        meta.put("stop_reason", delta.path("stop_reason").asText());
                    }
                    JsonNode usage = root.path("usage");
                    if (!usage.isMissingNode()) {
                        meta.put("output_tokens", usage.path("output_tokens").asInt());
                    }
                    if (!meta.isEmpty()) {
                        onMetadata.accept("message_delta", meta);
                    }
                }

                case "message_stop" -> onComplete.run();

                case "error" -> {
                    String errorMsg = root.path("error").path("message").asText("Unknown Anthropic error");
                    log.error("Anthropic stream error: {}", errorMsg);
                }

                case "ping" -> { /* heartbeat, ignore */ }
            }
        } catch (Exception e) {
            log.debug("Error parsing Anthropic SSE: {}", data, e);
        }
    }
}
