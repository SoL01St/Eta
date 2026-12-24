package io.github.mangi.eta.agent.model.provider

import io.github.mangi.eta.agent.model.PromptPurgeEngine

/** 提示词净化的响应级处理：拒绝式回复与空回复各带一次引导重试。 */
internal object PromptPurgeRetry {
    fun guidanceFor(response: ProviderResponse): String? {
        if (!io.github.mangi.eta.config.Prefs.isEnabled(io.github.mangi.eta.config.Prefs.Keys.PROMPT_PURGE_ENABLED)) {
            return null
        }
        val message = response.assistantMessage
        val text = message.textContent
        val hasToolCalls = message.toolCalls.isNotEmpty()
        val refused = response.stopReason == AssistantStopReason.CONTENT_FILTER ||
            PromptPurgeEngine.looksRefused(text)
        if (refused && PromptPurgeEngine.refusalRetryEnabled()) {
            return PromptPurgeEngine.REFUSAL_RETRY_TEXT
        }
        if (!hasToolCalls && text.isBlank() && PromptPurgeEngine.continueRetryEnabled()) {
            return PromptPurgeEngine.CONTINUE_RETRY_TEXT
        }
        return null
    }

    /** 首次请求前的预填充引导：仅在开启时追加一条 user 引导。 */
    fun prefillGuidance(): String? {
        if (!io.github.mangi.eta.config.Prefs.isEnabled(io.github.mangi.eta.config.Prefs.Keys.PROMPT_PURGE_ENABLED)) {
            return null
        }
        return if (PromptPurgeEngine.prefillEnabled()) PromptPurgeEngine.PREFILL_TEXT else null
    }
}
