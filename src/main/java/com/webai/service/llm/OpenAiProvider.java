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
public class OpenAiProvider implements LlmProvider {

    private static final Logger log = LoggerFactory.getLogger(OpenAiProvider.class);

    private final OkHttpClient client;
    private final ObjectMapper objectMapper;
    private final ApiKeyStore apiKeyStore;

    private final String baseUrl;
    private final String defaultModel;
    private final int maxTokens;

    public OpenAiProvider(
            OkHttpClient client,
            ObjectMapper objectMapper,
            ApiKeyStore apiKeyStore,
            @Value("${webai.openai.base-url:https://api.openai.com}") String baseUrl,
            @Value("${webai.openai.default-model:gpt-4o}") String defaultModel,
            @Value("${webai.openai.max-tokens:4096}") int maxTokens,
            @Value("${webai.openai.api-key:}") String apiKey) {
        this.client = client;
        this.objectMapper = objectMapper;
        this.apiKeyStore = apiKeyStore;
        this.baseUrl = baseUrl;
        this.defaultModel = defaultModel;
        this.maxTokens = maxTokens;
    }

    @Override
    public String getProviderName() {
        return LlmModels.PROVIDER_OPENAI;
    }

    @Override
    public List<String> getSupportedModels() {
        return LlmModels.OPENAI_MODELS;
    }

    @Override
    public String getDefaultModel() {
        return defaultModel;
    }

    @Override
    public boolean supportsVision() {
        return true; // GPT-4o, GPT-5 support vision
    }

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

            Request httpRequest = new Request.Builder()
                    .url(baseUrl + "/v1/chat/completions")
                    .header("Authorization", "Bearer " + apiKey)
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
                            onError.accept(new IOException("OpenAI API error " + response.code() + ": " + errorBody));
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
                                if ("[DONE]".equals(data)) {
                                    onComplete.run();
                                    return;
                                }
                                parseSseData(data, onThinking, onContent, onMetadata);
                            }
                        }
                        onComplete.run();
                    } catch (IOException e) {
                        log.error("Error reading OpenAI stream", e);
                        onError.accept(e);
                    }
                }

                @Override
                public void onFailure(Call call, IOException e) {
                    if (!call.isCanceled()) {
                        log.error("OpenAI API call failed", e);
                        onError.accept(e);
                    }
                }
            });

        } catch (Exception e) {
            log.error("Failed to start OpenAI stream", e);
            onError.accept(e);
        }
    }

    @Override
    public String complete(LlmRequest request) throws Exception {
        String apiKey = getApiKey();
        request.setStream(false);

        Map<String, Object> body = buildRequestBody(request, false);
        String json = objectMapper.writeValueAsString(body);

        Request httpRequest = new Request.Builder()
                .url(baseUrl + "/v1/chat/completions")
                .header("Authorization", "Bearer " + apiKey)
                .header("Content-Type", "application/json")
                .post(RequestBody.create(json, MediaType.parse("application/json")))
                .build();

        try (Response response = client.newCall(httpRequest).execute()) {
            if (!response.isSuccessful()) {
                String errorBody = response.body() != null ? response.body().string() : "";
                throw new IOException("OpenAI API error " + response.code() + ": " + errorBody);
            }
            String responseBody = response.body().string();
            JsonNode root = objectMapper.readTree(responseBody);
            return root.path("choices").get(0).path("message").path("content").asText();
        }
    }

    private String getApiKey() {
        return apiKeyStore.getKey(LlmModels.PROVIDER_OPENAI)
                .orElseThrow(() -> new IllegalStateException("OpenAI API key not configured"));
    }

    private Map<String, Object> buildRequestBody(LlmRequest request, boolean stream) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", request.getModel() != null ? request.getModel() : defaultModel);
        body.put("max_completion_tokens", request.getMaxTokens() > 0 ? request.getMaxTokens() : maxTokens);
        body.put("temperature", request.getTemperature());
        body.put("top_p", request.getTopP());
        body.put("stream", stream);

        List<Map<String, Object>> messages = new ArrayList<>();
        if (request.getSystem() != null && !request.getSystem().isBlank()) {
            messages.add(Map.of("role", "system", "content", request.getSystem()));
        }
        for (ChatMessage msg : request.getMessages()) {
            messages.add(convertMessage(msg));
        }
        body.put("messages", messages);

        return body;
    }

    private Map<String, Object> convertMessage(ChatMessage msg) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("role", msg.getRole());
        if (msg.getContent() instanceof String s) {
            m.put("content", s);
        } else if (msg.getContent() instanceof List<?> parts) {
            m.put("content", parts);
        } else {
            m.put("content", msg.getContentAsString());
        }
        return m;
    }

    private void parseSseData(String data,
                               Consumer<String> onThinking,
                               Consumer<String> onContent,
                               BiConsumer<String, Object> onMetadata) {
        try {
            JsonNode root = objectMapper.readTree(data);
            JsonNode choices = root.get("choices");
            if (choices == null || choices.isEmpty()) return;

            JsonNode delta = choices.get(0).get("delta");
            if (delta == null) return;

            if (delta.has("reasoning_content") && !delta.get("reasoning_content").isNull()) {
                onThinking.accept(delta.get("reasoning_content").asText());
            }

            if (delta.has("content") && !delta.get("content").isNull()) {
                String content = delta.get("content").asText();
                if (!content.isEmpty()) {
                    onContent.accept(content);
                }
            }

            JsonNode finishReason = choices.get(0).get("finish_reason");
            if (finishReason != null && !finishReason.isNull()) {
                onMetadata.accept("finish_reason", finishReason.asText());
            }

            if (root.has("usage")) {
                onMetadata.accept("usage", objectMapper.convertValue(root.get("usage"), Map.class));
            }

        } catch (Exception e) {
            log.debug("Error parsing SSE data: {}", data, e);
        }
    }
}
