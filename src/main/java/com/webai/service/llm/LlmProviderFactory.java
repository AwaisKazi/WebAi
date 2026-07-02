package com.webai.service.llm;

import com.webai.model.LlmModels;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.*;

/**
 * Routes a model name to the correct LlmProvider implementation.
 * Model name prefix determines the provider:
 *   claude-* → Anthropic
 *   gpt-*, o1*, o3* → OpenAI
 *   deepseek-* → DeepSeek
 */
@Component
public class LlmProviderFactory {

    private static final Logger log = LoggerFactory.getLogger(LlmProviderFactory.class);

    private final Map<String, LlmProvider> providersByModel = new HashMap<>();
    private final Map<String, LlmProvider> providersByName = new LinkedHashMap<>();
    private final List<LlmProvider> allProviders;

    public LlmProviderFactory(List<LlmProvider> providers) {
        this.allProviders = List.copyOf(providers);

        for (LlmProvider provider : providers) {
            providersByName.put(provider.getProviderName(), provider);
            for (String model : provider.getSupportedModels()) {
                providersByModel.put(model.toLowerCase(), provider);
            }
        }

        log.info("LLM Provider Factory initialized with {} providers: {}",
                providers.size(),
                providersByName.keySet());
    }

    /**
     * Get the provider for a specific model name.
     */
    public LlmProvider getProvider(String model) {
        if (model == null) return getDefaultProvider();

        // Direct match first
        LlmProvider provider = providersByModel.get(model.toLowerCase());
        if (provider != null) return provider;

        // Prefix match (e.g., "claude-" prefix → Anthropic)
        String providerName = LlmModels.getProvider(model);
        if (providerName != null) {
            return providersByName.get(providerName);
        }

        // Fallback to default
        log.warn("Unknown model '{}', falling back to default provider", model);
        return getDefaultProvider();
    }

    /**
     * Get provider by name (e.g., "anthropic", "openai", "deepseek").
     */
    public LlmProvider getProviderByName(String name) {
        return providersByName.get(name.toLowerCase());
    }

    /**
     * Returns the default provider (first available).
     */
    public LlmProvider getDefaultProvider() {
        if (!allProviders.isEmpty()) {
            return allProviders.get(0);
        }
        throw new IllegalStateException("No LLM providers available");
    }

    /**
     * List all providers that have API keys configured.
     */
    public List<LlmProvider> getAvailableProviders() {
        return allProviders;
    }

    /**
     * Get all supported model names across all providers.
     */
    public List<String> getAllModels() {
        return new ArrayList<>(providersByModel.keySet());
    }

    /**
     * Get models for a specific provider.
     */
    public List<String> getModelsForProvider(String providerName) {
        LlmProvider provider = providersByName.get(providerName.toLowerCase());
        if (provider != null) {
            return provider.getSupportedModels();
        }
        return List.of();
    }
}
