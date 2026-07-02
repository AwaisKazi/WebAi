package com.webai.controller;

import com.webai.model.ChatMessage;
import com.webai.model.LlmModels;
import com.webai.service.ApiKeyStore;
import com.webai.service.llm.LlmProvider;
import com.webai.service.llm.LlmProviderFactory;
import com.webai.service.llm.LlmRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/setup")
public class SetupController {

    private static final Logger log = LoggerFactory.getLogger(SetupController.class);

    private final ApiKeyStore apiKeyStore;
    private final LlmProviderFactory providerFactory;

    public SetupController(ApiKeyStore apiKeyStore, LlmProviderFactory providerFactory) {
        this.apiKeyStore = apiKeyStore;
        this.providerFactory = providerFactory;
    }

    /**
     * Check if any provider has an API key configured.
     * Frontend calls this on load to decide: show setup page or chat UI.
     */
    @GetMapping("/status")
    public ResponseEntity<Map<String, Object>> getStatus() {
        boolean configured = apiKeyStore.hasAnyKey();
        List<String> providers = apiKeyStore.getAvailableProviders();
        List<Map<String, String>> providerInfo = apiKeyStore.getAvailableProviderInfo();

        return ResponseEntity.ok(Map.of(
                "configured", configured,
                "providers", providers,
                "providerInfo", providerInfo
        ));
    }

    /**
     * Verify an API key by sending a "Hello" test message.
     * On success, stores the key in ApiKeyStore (in-memory only).
     */
    @PostMapping("/verify")
    public ResponseEntity<Map<String, Object>> verifyKey(@RequestBody Map<String, String> request) {
        String apiKey = request.get("apiKey");
        String provider = request.get("provider");
        String model = request.get("model");

        // Validate inputs
        if (apiKey == null || apiKey.isBlank()) {
            return ResponseEntity.badRequest().body(Map.of(
                    "success", false,
                    "error", "API key is required"
            ));
        }

        if (provider == null || provider.isBlank()) {
            return ResponseEntity.badRequest().body(Map.of(
                    "success", false,
                    "error", "Provider is required. Choose: anthropic, openai, deepseek"
            ));
        }

        String normalizedProvider = provider.toLowerCase().trim();
        if (!List.of("anthropic", "openai", "deepseek").contains(normalizedProvider)) {
            return ResponseEntity.badRequest().body(Map.of(
                    "success", false,
                    "error", "Unsupported provider: " + provider + ". Choose: anthropic, openai, deepseek"
            ));
        }

        // If no model specified, use provider default
        String effectiveModel = (model != null && !model.isBlank())
                ? model
                : LlmModels.getDefaultModel(normalizedProvider);

        log.info("Verifying API key for provider: {}, model: {}", normalizedProvider, effectiveModel);

        try {
            // Temporarily add the key so the provider can use it
            apiKeyStore.addRuntimeKey(normalizedProvider, apiKey, effectiveModel);

            // Get the provider and send a test "Hello" message
            LlmProvider llmProvider = providerFactory.getProvider(effectiveModel);

            LlmRequest testRequest = new LlmRequest();
            testRequest.setModel(effectiveModel);
            testRequest.setMaxTokens(50);
            testRequest.setTemperature(0.0);
            testRequest.getMessages().add(new ChatMessage("user", "Hello"));

            String response = llmProvider.complete(testRequest);

            log.info("API key verification succeeded for {}: {}", normalizedProvider,
                    response.substring(0, Math.min(100, response.length())));

            return ResponseEntity.ok(Map.of(
                    "success", true,
                    "provider", normalizedProvider,
                    "model", effectiveModel,
                    "response", response
            ));

        } catch (Exception e) {
            log.warn("API key verification failed for {}: {}", normalizedProvider, e.getMessage());

            // Authentication errors
            String msg = e.getMessage();
            if (msg != null && (msg.contains("401") || msg.contains("403") || msg.contains("auth")
                    || msg.contains("invalid") || msg.contains("Unauthorized"))) {
                return ResponseEntity.status(401).body(Map.of(
                        "success", false,
                        "error", "Authentication failed. Please check your API key."
                ));
            }

            // Network errors
            if (msg != null && (msg.contains("timeout") || msg.contains("connect")
                    || msg.contains("UnknownHost") || msg.contains("unreachable"))) {
                return ResponseEntity.status(503).body(Map.of(
                        "success", false,
                        "error", "Cannot reach the API. Check your network connection."
                ));
            }

            return ResponseEntity.status(502).body(Map.of(
                    "success", false,
                    "error", "API verification failed: " + (msg != null ? msg : "Unknown error")
            ));
        }
    }
}
