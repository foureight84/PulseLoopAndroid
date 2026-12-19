package com.pulseloop.coach.usage

/**
 * Ported from [CoachModelPrice] in CoachModelPricing.swift (iOS #65).
 * USD-per-1M-token rates for one model. `cachedInputPer1M` null means the model
 * isn't cache-priced, so cached input bills at the normal input rate.
 */
data class CoachModelPrice(
    val inputPer1M: Double,
    val cachedInputPer1M: Double?,
    val outputPer1M: Double,
)

/**
 * Ported from [CoachPricingCatalog] in CoachModelPricing.swift (iOS #65).
 * Estimates a turn's USD cost from token usage when the provider doesn't bill it
 * back (only OpenRouter reports exact cost). Keys are the provider model strings
 * used as `CoachFeatureFlags.model`; lookup is normalized (lowercase, strip the
 * OpenRouter `:online` web-search suffix), tries an exact match first, then the
 * longest matching key prefix, so a custom slug like `openai/gpt-5.5-preview`
 * still prices off `openai/gpt-5.5`.
 *
 * Unlike iOS there's no Apple on-device provider on Android, so [freeModels] only
 * carries `offline-stub`.
 */
object CoachPricingCatalog {
    /** Normalized-key → published list price, standard (non-batch) tier, updated
     *  December 2026 (iOS #146). Sources: platform OpenAI/Google/DeepSeek/MiniMax
     *  pricing pages, platform.claude.com pricing docs, and openrouter.ai model pages. Estimates
     *  only — OpenRouter's API-reported exact cost always takes precedence. Models
     *  that dropped out of the pickers keep their entry so a stored or Custom
     *  choice still prices. */
    private val table: Map<String, CoachModelPrice> = mapOf(
        // OpenAI (native). GPT-6 bills the whole request at 2x input / 1.5x output
        // above 272k input tokens.
        "gpt-6-luna" to CoachModelPrice(0.10, 0.01, 0.50),
        "gpt-6.1-terra" to CoachModelPrice(0.40, 0.04, 2.00),
        "gpt-6.1-sol" to CoachModelPrice(2.00, 0.10, 10.00),
        "gpt-6.2-sol" to CoachModelPrice(2.00, 0.10, 10.00),
        "gpt-6.2-astra" to CoachModelPrice(8.00, 0.40, 40.00),
        "gpt-6-astra" to CoachModelPrice(10.00, 1.00, 50.00),
        "gpt-5.4-mini" to CoachModelPrice(0.75, 0.075, 4.50),
        "gpt-5.4" to CoachModelPrice(2.50, 0.25, 15.00),
        "gpt-5.5" to CoachModelPrice(5.00, 0.50, 30.00),
        // Gemini (native). gemini-2.0-flash was shut down June 1 2026 and has no
        // published price; it intentionally has no entry so the UI reports
        // "cost unavailable".
        // Google doubles 3.8 Flash's rates on Jan 1 2027.
        "gemini-3.8-flash" to CoachModelPrice(0.75, 0.075, 3.75),
        "gemini-3.5-flash-lite" to CoachModelPrice(0.30, 0.03, 2.50),
        "gemini-4-argon" to CoachModelPrice(4.00, 0.20, 20.00),
        "gemini-4-hydrogen" to CoachModelPrice(1.50, 0.075, 7.50),
        "gemini-4-neon" to CoachModelPrice(3.00, 0.15, 15.00),
        "gemini-4-carbon" to CoachModelPrice(4.00, 0.20, 20.00),
        "gemini-2.5-flash" to CoachModelPrice(0.30, 0.03, 2.50),
        "gemini-2.5-pro" to CoachModelPrice(1.25, 0.125, 10.00), // <=200k-token tier; >200k bills 2x
        // OpenRouter (vendor/model slugs). List prices match the vendors';
        // cached rates use the vendor cache-read price.
        "anthropic/claude-sonnet-5.5" to CoachModelPrice(2.00, 0.10, 10.00),
        "anthropic/claude-opus-5.5" to CoachModelPrice(4.00, 0.20, 20.00),
        "anthropic/claude-haiku-5.5" to CoachModelPrice(0.10, 0.01, 0.50), // <=100k-token tier
        "anthropic/claude-fable-5.2" to CoachModelPrice(8.00, 0.20, 40.00),
        "openai/gpt-6.2-astra" to CoachModelPrice(8.00, 0.40, 40.00),
        "openai/gpt-6.2-sol" to CoachModelPrice(2.00, 0.10, 10.00),
        "openai/gpt-6.1-sol" to CoachModelPrice(2.00, 0.10, 10.00),
        "openai/gpt-6-luna" to CoachModelPrice(0.10, 0.01, 0.50),
        "google/gemini-4-argon" to CoachModelPrice(4.00, 0.20, 20.00),
        "google/gemini-4-neon" to CoachModelPrice(3.00, 0.15, 15.00),
        "google/gemini-3.8-flash" to CoachModelPrice(0.825, 0.0825, 4.125),
        "google/gemini-3.5-flash-lite" to CoachModelPrice(0.30, 0.03, 2.50),
        "deepseek/deepseek-v4.1-flash-1017" to CoachModelPrice(0.02, 0.001, 0.20),
        "deepseek/deepseek-v4.1-flash" to CoachModelPrice(0.051, 0.018, 0.567),
        "anthropic/claude-sonnet-4.6" to CoachModelPrice(3.00, 0.30, 15.00),
        "anthropic/claude-opus-4.7" to CoachModelPrice(5.00, 0.50, 25.00),
        "openai/gpt-5.5" to CoachModelPrice(5.00, 0.50, 30.00),
        "openai/gpt-5.4-mini" to CoachModelPrice(0.75, 0.075, 4.50),
        "google/gemini-2.5-flash" to CoachModelPrice(0.30, 0.03, 2.50),
        "google/gemini-2.5-pro" to CoachModelPrice(1.25, 0.125, 10.00),
        "deepseek/deepseek-v4-flash" to CoachModelPrice(0.09, null, 0.18), // OpenRouter routes below DeepSeek's direct $0.14/$0.28
        // MiniMax. M2-era rates are kept for historical usage.
        "minimax-m3.1-flash" to CoachModelPrice(0.15, 0.015, 0.60),
        "minimax-m3" to CoachModelPrice(0.30, 0.06, 1.20), // <=512k-token tier; >512k bills 2x
        "minimax-m2.7" to CoachModelPrice(0.30, 0.06, 1.20),
        "minimax-m2.7-highspeed" to CoachModelPrice(0.60, 0.06, 2.40),
        "minimax-m2.5" to CoachModelPrice(0.30, 0.03, 1.20),
        "minimax-m2.5-highspeed" to CoachModelPrice(0.60, 0.03, 2.40),
        "minimax-m2.1" to CoachModelPrice(0.30, 0.03, 1.20),
        "minimax-m2.1-highspeed" to CoachModelPrice(0.60, 0.03, 2.40),
        "minimax-m2" to CoachModelPrice(0.30, 0.03, 1.20),
    )

    /** The model strings that always cost $0 (local / scripted). */
    private val freeModels: Set<String> = setOf("offline-stub")

    /**
     * Cost for a turn, given the provider that ran it. A self-hosted model costs the user nothing
     * per token no matter what it's called, and its name (`qwen3:8b`, `Llama-3.3-70B`, or blank on
     * llama.cpp) would otherwise fall through to the longest-prefix match and, at worst, price a
     * local run at a cloud rate. Provider-blind callers keep the two-arg form.
     *
     * [providerRaw] is `CoachProviderMode.rawValue` as persisted on the message; unknown/null
     * values fall through to the catalog.
     */
    fun cost(model: String, usage: CoachTokenUsage, providerRaw: String?): Double? =
        if (providerRaw == com.pulseloop.coach.config.CoachProviderMode.LOCAL_OPENAI_COMPAT.rawValue) 0.0
        else cost(model, usage)

    /** The estimated USD cost of [usage] for [model]. Returns 0 for offline
     *  models, `null` for an unrecognized model, else the priced estimate. */
    fun cost(model: String, usage: CoachTokenUsage): Double? {
        val price = price(model) ?: return null
        val cachedRate = price.cachedInputPer1M ?: price.inputPer1M
        val uncachedInput = maxOf(0, usage.inputTokens - usage.cachedInputTokens)
        return (uncachedInput * price.inputPer1M
            + usage.cachedInputTokens * cachedRate
            + usage.outputTokens * price.outputPer1M) / 1_000_000
    }

    /** Resolves a model string to its price. Free models resolve to an all-zero
     *  price; unknown models return `null`. */
    fun price(model: String): CoachModelPrice? {
        val key = normalize(model)
        if (key in freeModels) return CoachModelPrice(0.0, 0.0, 0.0)
        table[key]?.let { return it }
        // Longest-prefix fallback: a custom slug like `openai/gpt-5.5-preview`
        // prices off the longest catalog key that it starts with.
        return table.entries.filter { key.startsWith(it.key) }.maxByOrNull { it.key.length }?.value
    }

    /** Lowercases and strips the OpenRouter `:online` web-search suffix so both
     *  the web-search and plain variants of a slug price the same. */
    private fun normalize(model: String): String {
        val key = model.lowercase().trim()
        return key.removeSuffix(":online")
    }
}
