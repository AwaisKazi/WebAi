package com.webai.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Manages API keys from two sources:
 * 1. application.yml properties (loaded at startup, immutable at runtime)
 * 2. Runtime keys added via the setup/onboarding flow (in-memory only, cleared on restart)
 *
 * Runtime keys take priority over property keys.
 */
@Service
public class ApiKeyStore {

    private static final Logger log = LoggerFactory.getLogger(ApiKeyStore.class);

    // Keys from application.yml
    private final Map<String, String> propertyKeys = new HashMap<>();

    // Keys added at runtime via setup flow
    private final Map<String, ProviderKey> runtimeKeys = new ConcurrentHashMap<>();

    public record ProviderKey(String apiKey, String provider, String model) {}

    public ApiKeyStore(
            @Value("${webai.anthropic.api-key:}") String anthropicKey,
            @Value("${webai.openai.api-key:}") String openaiKey,
            @Value("${webai.deepseek.api-key:}") String deepseekKey) {

        if (anthropicKey != null && !anthropicKey.isBlank()) {
            propertyKeys.put("anthropic", anthropicKey);
            log.info("Anthropic API key loaded from configuration");
        }
        if (openaiKey != null && !openaiKey.isBlank()) {
            propertyKeys.put("openai", openaiKey);
            log.info("OpenAI API key loaded from configuration");
        }
        if (deepseekKey != null && !deepseekKey.isBlank()) {
            propertyKeys.put("deepseek", deepseekKey);
            log.info("DeepSeek API key loaded from configuration");
        }

        if (propertyKeys.isEmpty()) {
            log.info("No API keys found in configuration — setup/onboarding will be required");
        }
    }

    /**
     * Add a runtime API key after successful verification.
     */
    public void addRuntimeKey(String provider, String apiKey, String model) {
        runtimeKeys.put(provider.toLowerCase(), new ProviderKey(apiKey, provider.toLowerCase(), model));
        log.info("Runtime API key added for provider: {}", provider);
    }

    /**
     * Get the API key for a provider. Checks runtime keys first, then property keys.
     */
    public Optional<String> getKey(String provider) {
        String p = provider.toLowerCase();
        ProviderKey runtime = runtimeKeys.get(p);
        if (runtime != null) {
            return Optional.of(runtime.apiKey());
        }
        return Optional.ofNullable(propertyKeys.get(p));
    }

    /**
     * Get the default model for a provider (from runtime or property config).
     */
    public Optional<String> getDefaultModel(String provider) {
        String p = provider.toLowerCase();
        ProviderKey runtime = runtimeKeys.get(p);
        if (runtime != null && runtime.model() != null) {
            return Optional.of(runtime.model());
        }
        return Optional.empty();
    }

    /**
     * Check if ANY provider has a configured key (property or runtime).
     */
    public boolean hasAnyKey() {
        return !getAvailableProviders().isEmpty();
    }

    /**
     * List all providers that have a configured key.
     */
    public List<String> getAvailableProviders() {
        Set<String> providers = new LinkedHashSet<>();
        providers.addAll(propertyKeys.keySet());
        providers.addAll(runtimeKeys.keySet());
        return new ArrayList<>(providers);
    }

    /**
     * Get all configured providers with their default models.
     */
    public List<Map<String, String>> getAvailableProviderInfo() {
        List<Map<String, String>> result = new ArrayList<>();
        for (String provider : getAvailableProviders()) {
            Map<String, String> info = new LinkedHashMap<>();
            info.put("provider", provider);
            info.put("hasKey", "true");
            info.put("source", runtimeKeys.containsKey(provider) ? "runtime" : "properties");
            Optional<String> model = getDefaultModel(provider);
            model.ifPresent(m -> info.put("defaultModel", m));
            result.add(info);
        }
        return result;
    }
}
