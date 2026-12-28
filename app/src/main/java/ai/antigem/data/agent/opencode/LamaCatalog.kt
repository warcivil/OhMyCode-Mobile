package ai.antigem.data.agent.opencode

import java.time.Instant
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull

/** Same wire format as OhMyCode desktop. Missing billing fields must never become zero. */
internal data class LamaRates(
    val input: Double,
    val output: Double,
    val read: Double?,
    val write: Double?,
    val writeHour: Double?,
)

internal data class LamaTariff(
    val base: LamaRates? = null,
    val threshold: Long? = null,
    val above: LamaRates? = null,
    val minimumRub: Double? = null,
    val requestRub: Double? = null,
)

internal enum class LamaStatus {
    UP, SLOW, DOWN, UNKNOWN;
    val available get() = this == UP || this == SLOW
}

internal data class LamaHistory(val percent: Double?, val segments: List<String>, val checks: Long?)

internal data class LamaHealth(
    val checked: Long? = null,
    val up: Boolean? = null,
    val disabled: Boolean = false,
    val live: String? = null,
    val ttftMs: Double? = null,
    val history: Map<String, LamaHistory> = emptyMap(),
) {
    fun status(now: Long): LamaStatus = when {
        disabled -> LamaStatus.DOWN
        checked == null || up == null || now - checked !in -60_000L..4_500_000L -> LamaStatus.UNKNOWN
        !up || live == "red" -> LamaStatus.DOWN
        live == "orange" || (ttftMs ?: 0.0) >= 30_000 -> LamaStatus.SLOW
        else -> LamaStatus.UP
    }
}

private val routeId = Regex("r[1-9][0-9]*")
internal val lamaModelId = Regex("[a-zA-Z0-9][a-zA-Z0-9._-]{0,63}")

private fun JsonElement?.amount(): Double? =
    (this as? JsonPrimitive)?.takeUnless { it.isString }?.doubleOrNull?.takeIf { it.isFinite() && it >= 0 }

private fun JsonArray?.rates(): LamaRates? {
    if (this == null) return null
    return LamaRates(
        getOrNull(0).amount() ?: return null, getOrNull(1).amount() ?: return null,
        getOrNull(2).amount(), getOrNull(3).amount(), getOrNull(4).amount(),
    )
}

private fun JsonObject?.longRates(): LamaRates? {
    if (this == null) return null
    return LamaRates(
        get("input").amount() ?: return null, get("output").amount() ?: return null,
        get("cache_read").amount(), get("cache_write_5m").amount(), get("cache_write_1h").amount(),
    )
}

private fun JsonObject.health() = LamaHealth(
    checked = str("checked_at")?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() },
    up = bool("is_up"),
    disabled = bool("api_temporarily_disabled") == true,
    live = str("live_status"),
    ttftMs = get("ttft_ms").amount(),
    history = listOf("24h", "7d", "30d").mapNotNull { period ->
        val entry = o("history").o(period) ?: return@mapNotNull null
        val segments = entry.a("segments").orEmpty().takeLast(48)
        val counts = segments.mapNotNull { it.obj().long("total")?.takeIf { n -> n in 0..Int.MAX_VALUE } }
        period to LamaHistory(
            entry["availability_pct"].amount()?.takeIf { it <= 100 },
            segments.map { it.obj().str("state") ?: "unknown" },
            counts.sum().takeIf { counts.isNotEmpty() && counts.size == segments.size },
        )
    }.toMap(),
)

internal data class LamaAccount(
    val status: String,
    val balance: Double? = null,
    val routes: Map<String, List<String>>? = null,
    val prices: Map<String, LamaRates> = emptyMap(),
) {
    companion object {
        fun parse(output: JsonObject): LamaAccount {
            val status = output.str("status") ?: "unavailable"
            if (status != "ready") return LamaAccount(status)
            if (output.str("currency") != "RUB") return LamaAccount("unavailable")
            val balance = output.dbl("balance")?.takeIf { it.isFinite() } ?: return LamaAccount("unavailable")
            val routes = output.o("desktop_routes")?.mapValues { (_, order) ->
                order.arr().orEmpty().mapNotNull { (it as? JsonPrimitive)?.content?.takeIf(routeId::matches) }.distinct()
            }
            val prices = output.o("desktop_prices").orEmpty().mapNotNull { (id, value) ->
                value.arr().rates()?.let { id to it }
            }.toMap()
            return LamaAccount(status, balance, routes, prices)
        }
    }
}

internal data class LamaCatalog(
    val tariffs: Map<String, LamaTariff>,
    val routes: Map<String, List<String>>,
    val health: Map<String, LamaHealth>,
    val rubPerUsd: Double,
) {
    /** Explicit per-device choices outrank the automatic rate from the account. */
    fun tariff(model: String, account: LamaAccount?): LamaTariff? {
        val direct = tariffs[model]
        if (direct?.requestRub != null) return direct
        val first = account?.routes?.get(model)?.firstOrNull()
        if (first != null && first in routes[model].orEmpty()) return tariffs["$model-$first"]
        val price = account?.prices?.get(model)
        if (price != null) return (direct ?: LamaTariff()).copy(base = price)
        if (direct != null) return direct
        val prefix = tariffs.keys.filter { model.startsWith(it) && tariffs[it]?.base != null }.maxByOrNull { it.length }
        return tariffs[prefix]
    }

    companion object {
        fun parse(root: JsonObject): LamaCatalog {
            require(root.str("unit") == "USD/1M tokens")
            val rate = requireNotNull(root["usd_rub_rate"].amount()?.takeIf { it > 0 })
            val prices = requireNotNull(root.o("prices"))
            val fixed = root.o("request_prices_rub")
            val tariffs = (prices.keys + fixed.orEmpty().keys).mapNotNull { model ->
                val request = fixed?.get(model).amount()
                val base = prices.a(model).rates()
                if (base == null && request == null) return@mapNotNull null
                val tier = root.o("long_context").o(model)
                val above = tier.longRates()
                model to LamaTariff(
                    base = base.takeIf { request == null },
                    threshold = tier.long("input_tokens_above")?.takeIf { it > 0 && above != null },
                    above = above,
                    minimumRub = root.o("minimum_rub")?.get(model).amount(),
                    requestRub = request,
                )
            }.toMap()
            require(tariffs.isNotEmpty())
            val routes = root.o("routes").orEmpty().mapValues { (model, values) ->
                values.obj().orEmpty().keys.filter { id ->
                    routeId.matches(id) && values.obj().str(id) == "$model-$id" && tariffs["$model-$id"]?.base != null
                }.sortedWith(compareBy({ it.length }, { it }))
            }
            val health = buildMap {
                root.o("models").orEmpty().forEach { (model, raw) ->
                    val entry = raw.obj() ?: return@forEach
                    put(model, entry.health())
                    entry.o("providers").orEmpty().forEach { (id, status) ->
                        if (id in routes[model].orEmpty()) status.obj()?.let { put("$model-$id", it.health()) }
                    }
                }
            }
            return LamaCatalog(tariffs, routes, health, rate)
        }
    }
}

/** Checked routes are the wire order. Moving or disabling a route never sorts the remaining rows. */
internal data class LamaOrder(
    val rows: List<String>,
    val enabled: Set<String>,
    val automatic: Boolean,
) {
    val active get() = if (automatic) rows else rows.filter { it in enabled }
    val order get() = if (automatic) emptyList() else active

    fun toggle(id: String): LamaOrder {
        if (automatic || id !in rows || (id in enabled && enabled.size == 1)) return this
        return copy(enabled = if (id in enabled) enabled - id else enabled + id)
    }

    fun move(id: String, delta: Int): LamaOrder {
        val from = rows.indexOf(id)
        val to = from + delta
        if (automatic || from < 0 || to !in rows.indices) return this
        return copy(rows = rows.toMutableList().apply { add(to, removeAt(from)) })
    }

    fun primary(id: String): LamaOrder {
        if (id !in rows) return this
        return copy(automatic = false, rows = listOf(id) + (rows - id), enabled = enabled + id)
    }

    companion object {
        fun initial(ids: List<String>, saved: List<String>, previous: List<String> = emptyList()): LamaOrder {
            val active = saved.distinct().filter { it in ids }
            val prior = previous.distinct().filter { it in ids }
            val head = if (prior.filter { it in active } == active) prior else active
            return LamaOrder(head + ids.filterNot { it in head }, active.ifEmpty { ids }.toSet(), active.isEmpty())
        }
    }
}
