package ai.antigem.data.agent.opencode

import kotlinx.serialization.json.JsonObject

/** Keep action identifiers stable in stored transcripts. The rendered copy follows the phone's locale. */
internal enum class LamaFailure(val action: String) {
    BALANCE("lama_balance"), AUTH("opencode_providers"), BLOCKED("lama_blocked"),
    LIMIT("lama_rate_limit"), CONTEXT("lama_context"), UNAVAILABLE("lama_unavailable"), CONNECTION("lama_connection")
}

/** Mirrors desktop generation-error.ts. A status inside a tool result is not a provider failure. */
internal fun lamaFailure(err: JsonObject): LamaFailure? {
    val type = err.str("type").orEmpty().lowercase()
    if (!type.startsWith("provider.") || type == "provider.content-filter") return null
    val status = err.long("status")
    val body = err.o("response").str("body")?.takeIf { it.length <= 65536 }
        ?.let { runCatching { OpenCodeJson.parseToJsonElement(it) as? JsonObject }.getOrNull() }
    val code = body.o("error").str("code") ?: err.str("code")
    val message = listOfNotNull(err.str("message"), body.o("error").str("message"), body.str("detail")).joinToString(" ").lowercase()
    return when {
        status == 402L || code in setOf("insufficient_funds", "insufficient_balance") -> LamaFailure.BALANCE
        status == 401L || type == "provider.auth" -> LamaFailure.AUTH
        status == 403L -> LamaFailure.BLOCKED
        status == 429L || type == "provider.rate-limit" -> LamaFailure.LIMIT
        status == 413L || code == "context_length_exceeded" || CONTEXT_ERROR.containsMatchIn(message) -> LamaFailure.CONTEXT
        status == 404L || code in setOf("model_not_found", "model_temporarily_unavailable") || type == "provider.no-route" -> LamaFailure.UNAVAILABLE
        type == "provider.timeout" || type == "provider.transport" -> LamaFailure.CONNECTION
        type == "provider.internal" || (status ?: 0) >= 500 -> LamaFailure.UNAVAILABLE
        listOf("invalid api key", "invalid_api_key", "incorrect api key", "not signed in", "invalid token", "unauthorized").any { it in message } -> LamaFailure.AUTH
        else -> null
    }
}

private val CONTEXT_ERROR = Regex("context.{0,40}(exceed|too (long|large))|maximum context length")
