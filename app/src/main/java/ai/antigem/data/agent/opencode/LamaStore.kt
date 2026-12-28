package ai.antigem.data.agent.opencode

import ai.antigem.data.preferences.AuthPreferences
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import okhttp3.OkHttpClient
import okhttp3.Request

internal const val LAMA_PROVIDER = "ohmylama"
internal const val LAMA_TOPUP_URL = "https://ohmylama.ru/subscription#topup"
private const val PUBLIC_SNAPSHOT = "https://ohmylama.ru/api/models/desktop/snapshot"
private const val PRICE_TTL = 900_000L

internal data class LamaView(
    val catalog: LamaCatalog? = null,
    val account: LamaAccount? = null,
    val catalogAt: Long = 0,
    val accountAt: Long = 0,
    val catalogFailed: Boolean = false,
    val epoch: Long = 0,
) {
    fun status(id: String, now: Long): LamaStatus {
        if (catalogFailed || now - catalogAt !in 0L..120_000L) return LamaStatus.UNKNOWN
        return catalog?.health?.get(id)?.status(now) ?: LamaStatus.UNKNOWN
    }
}

/** Public snapshot and authenticated account travel separately. Never give bridge credentials to the public API. */
internal class LamaStore(
    private val cacheDir: File,
    private val rpc: suspend (String, String, JsonObject) -> JsonObject,
    private val endpoint: () -> String = { AuthPreferences.currentBridgeHttpUrl.trimEnd('/') },
    private val download: () -> JsonObject = ::downloadSnapshot,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val publicLock = Mutex()
    private val accountLock = Mutex()
    private val generation = AtomicLong()
    private val current = MutableStateFlow(LamaView())
    val state = current.asStateFlow()
    @Volatile private var owner = ""
    private val priceFile get() = File(cacheDir, "ohmycode-public-rates-v1.json")
    private val layouts = mutableMapOf<String, List<String>>()

    @Synchronized
    fun invalidateAccount() {
        owner = endpoint()
        val epoch = generation.incrementAndGet()
        layouts.clear()
        current.update { it.copy(account = null, accountAt = 0, epoch = epoch) }
    }

    @Synchronized
    fun layout(model: String) = layouts[model].orEmpty()

    suspend fun refresh(force: Boolean = false) = coroutineScope {
        if (owner != endpoint()) invalidateAccount()
        launch(Dispatchers.IO) { loadCatalog(force) }
        launch(Dispatchers.IO) { loadAccount(force) }
    }

    private suspend fun loadCatalog(force: Boolean) = publicLock.withLock {
        val now = clock()
        val old = current.value
        if (!force && old.catalog != null && !old.catalogFailed && now - old.catalogAt in 0L until 60_000L) return@withLock
        if (old.catalog == null && priceFile.isFile && now - priceFile.lastModified() in 0L until PRICE_TTL) {
            runCatching { LamaCatalog.parse(requireNotNull(Json.parseToJsonElement(priceFile.readText()).obj())) }
                .getOrNull()?.let { cached ->
                    current.update { it.copy(catalog = cached, catalogAt = priceFile.lastModified()) }
                }
        }
        try {
            val root = download()
            val catalog = LamaCatalog.parse(root)
            current.update { it.copy(catalog = catalog, catalogAt = clock(), catalogFailed = false) }
            // Cache prices only. Never resurrect green status dots after a restart.
            runCatching {
                val temp = File.createTempFile("lama-rates", ".tmp", cacheDir)
                try {
                    temp.writeText(JsonObject(root.filterKeys { it in cacheFields }).toString())
                    check(temp.renameTo(priceFile))
                } finally {
                    temp.delete()
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            current.update { view ->
                view.copy(catalogFailed = true, catalog = view.catalog?.takeIf { clock() - view.catalogAt in 0L until PRICE_TTL })
            }
        }
    }

    private suspend fun loadAccount(force: Boolean) = accountLock.withLock {
        val before = current.value
        if (!force && before.account != null && clock() - before.accountAt in 0L until 25_000L) return@withLock
        val target = owner
        if (target != endpoint()) return@withLock
        val account = try {
            LamaAccount.parse(rpc(target, "get", buildJsonObject {}))
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            LamaAccount("unavailable")
        }
        current.update { view ->
            if (view.epoch != before.epoch || target != endpoint()) view
            else view.copy(account = account, accountAt = clock())
        }
    }

    /** Serialize saves with account reads. Refuse a stale sheet if the target or route set changed. */
    suspend fun save(model: String, draft: LamaOrder, expected: LamaView): Boolean = withContext(Dispatchers.IO) {
        accountLock.withLock {
            val target = owner
            val view = current.value
            val orders = view.account?.routes ?: return@withLock false
            val ids = view.catalog?.routes?.get(model) ?: return@withLock false
            if (target != endpoint() || view.catalogFailed || clock() - view.catalogAt !in 0L until PRICE_TTL ||
                view.epoch != expected.epoch || orders[model] != expected.account?.routes?.get(model) ||
                !lamaModelId.matches(model) || ids.size < 2 || ids != expected.catalog?.routes?.get(model) ||
                draft.rows.sorted() != ids.sorted() || draft.active.isEmpty() || draft.order.size > 16
            ) return@withLock false
            val input = buildJsonObject {
                put("model", model)
                putJsonArray("order") { draft.order.forEach { add(JsonPrimitive(it)) } }
            }
            val saved = try {
                rpc(target, "saveRoutes", input).bool("saved") == true
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
            synchronized(this@LamaStore) {
                if (!saved || target != endpoint() || current.value.epoch != expected.epoch) return@synchronized false
                layouts[model] = draft.rows
                current.update {
                    it.copy(
                        account = view.account.copy(
                            routes = orders + (model to draft.order),
                            prices = view.account.prices - model,
                        ),
                        accountAt = 0,
                    )
                }
                true
            }
        }
    }

    companion object {
        private val cacheFields = setOf("unit", "prices", "routes", "long_context", "minimum_rub", "request_prices_rub", "usd_rub_rate")
        private val http by lazy {
            OkHttpClient.Builder().callTimeout(12, TimeUnit.SECONDS).followRedirects(false).build()
        }
        private fun downloadSnapshot(): JsonObject {
            val request = Request.Builder().url(PUBLIC_SNAPSHOT).build()
            return http.newCall(request).execute().use { response ->
                check(response.isSuccessful)
                requireNotNull(Json.parseToJsonElement(requireNotNull(response.body).string()).obj())
            }
        }
    }
}
