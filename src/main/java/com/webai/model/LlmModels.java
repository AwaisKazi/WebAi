package com.webai.model;

import java.util.List;

/**
 * Central registry of all supported LLM models and their provider mappings.
 */
public final class LlmModels {

    private LlmModels() {}

    // ── Provider names ──
    public static final String PROVIDER_ANTHROPIC = "anthropic";
    public static final String PROVIDER_OPENAI = "openai";
    public static final String PROVIDER_DEEPSEEK = "deepseek";

    // ── Anthropic models ──
    public static final String CLAUDE_OPUS_4_8 = "claude-opus-4-8";
    public static final String CLAUDE_SONNET_4_6 = "claude-sonnet-4-6";
    public static final String CLAUDE_HAIKU_4_5 = "claude-haiku-4-5";
    public static final String CLAUDE_FABLE_5 = "claude-fable-5";
    public static final List<String> ANTHROPIC_MODELS = List.of(
            CLAUDE_OPUS_4_8, CLAUDE_SONNET_4_6, CLAUDE_HAIKU_4_5, CLAUDE_FABLE_5
    );

    // ── OpenAI models ──
    public static final String GPT_5 = "gpt-5";
    public static final String GPT_4O = "gpt-4o";
    public static final String GPT_4O_MINI = "gpt-4o-mini";
    public static final String O3_MINI = "o3-mini";
    public static final String O1 = "o1";
    public static final List<String> OPENAI_MODELS = List.of(
            GPT_5, GPT_4O, GPT_4O_MINI, O3_MINI, O1
    );

    // ── DeepSeek models ──
    public static final String DEEPSEEK_V4_PRO = "deepseek-v4-pro";
    public static final String DEEPSEEK_V4_FLASH = "deepseek-v4-flash";
    public static final List<String> DEEPSEEK_MODELS = List.of(
            DEEPSEEK_V4_PRO, DEEPSEEK_V4_FLASH
    );

    /**
     * Get the provider name for a given model.
     */
    public static String getProvider(String model) {
        if (model == null) return null;
        String lower = model.toLowerCase();
        if (lower.startsWith("claude-") || lower.startsWith("fable-")) {
            return PROVIDER_ANTHROPIC;
        }
        if (lower.startsWith("gpt-") || lower.startsWith("o1") || lower.startsWith("o3")) {
            return PROVIDER_OPENAI;
        }
        if (lower.startsWith("deepseek-")) {
            return PROVIDER_DEEPSEEK;
        }
        return null;
    }

    /**
     * Get the default model for a provider.
     */
    public static String getDefaultModel(String provider) {
        return switch (provider) {
            case PROVIDER_ANTHROPIC -> CLAUDE_SONNET_4_6;
            case PROVIDER_OPENAI -> GPT_4O;
            case PROVIDER_DEEPSEEK -> DEEPSEEK_V4_FLASH;
            default -> null;
        };
    }
}
