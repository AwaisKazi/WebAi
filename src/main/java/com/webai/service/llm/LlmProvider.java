package com.webai.service.llm;

import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * Abstraction for different LLM API providers.
 * Each provider normalizes its specific API format into a unified callback interface.
 */
public interface LlmProvider {

    /** Which provider this is (e.g., "anthropic", "openai", "deepseek") */
    String getProviderName();

    /** Models this provider supports */
    List<String> getSupportedModels();

    /** Default model for this provider */
    String getDefaultModel();

    /**
     * Stream a chat completion.
     *
     * @param request    normalized request (messages, model, params)
     * @param onThinking called with each thinking/reasoning delta
     * @param onContent  called with each content delta
     * @param onMetadata called with metadata (finish_reason, usage, model, etc.)
     * @param onComplete called when the stream ends successfully
     * @param onError    called on any error
     */
    void streamChatCompletion(
            LlmRequest request,
            Consumer<String> onThinking,
            Consumer<String> onContent,
            BiConsumer<String, Object> onMetadata,
            Runnable onComplete,
            Consumer<Throwable> onError
    );

    /**
     * Non-streaming completion — used for the "Hello" verification during setup.
     *
     * @param request normalized request
     * @return the complete response text
     */
    String complete(LlmRequest request) throws Exception;

    /**
     * Whether this provider supports image (vision) input natively.
     */
    default boolean supportsVision() {
        return true;
    }
}
