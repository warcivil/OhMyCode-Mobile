package ai.antigem.data.agent.opencode

import java.io.File
import java.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private fun json(text: String) = Json.parseToJsonElement(text).jsonObject
private val snapshot = json("""
{
  "unit":"USD/1M tokens","usd_rub_rate":88.0,
  "prices":{
    "a":[0.10,0.50,0.00076,null,0.19],
    "a-r1":[1,2,null,0],"a-r2":[3,4],"a-r10":[0,8],
    "a-r3":[null,8],"a-r4":[5,-9],"a-r5":[5,7],
    "a-r0":[2,1],"a-test":[1,1],"fixed":[0,0]
  },
  "long_context":{"a-r1":{"input_tokens_above":272000,"input":2,"output":6,"cache_read":0.009,"cache_write_5m":1}},
  "minimum_rub":{"a-r1":0.01},
  "request_prices_rub":{"fixed":0.23},
  "routes":{"a":{"r2":"a-r2","r10":"a-r10","r1":"a-r1","r3":"a-r3","r4":"a-r4","r5":"a-r1","r0":"a-r0","test":"a-test"}},
  "models":{"a":{"is_up":true,"providers":{
    "r1":{"checked_at":"2026-12-28T13:00:00+00:00","is_up":true,"ttft_ms":1450,
        "history":{"24h":{"availability_pct":50,"segments":[{"state":"up"},{"state":"down"}]}}},
    "r2":{"checked_at":"bad","is_up":true},
    "r10":{"api_temporarily_disabled":true}
  }}}
}
""")
private val ready = json("""{"status":"ready","balance":123.09,"currency":"RUB","desktop_routes":{"a":["r2"]},"desktop_prices":{"a":[6,7]}}""")

class LamaCatalogTest {
    private val catalog = LamaCatalog.parse(snapshot)
    private val now = Instant.parse("2026-12-28T13:00:00Z").toEpochMilli()

    @Test fun onlyExactValidPricedRoutesInNumericOrder() {
        assertEquals(listOf("r1","r2","r10"), catalog.routes["a"])
        assertNull(catalog.tariffs["a-r1"]?.base?.read)
        assertEquals(0.0, catalog.tariffs["a-r1"]?.base?.write)
        assertEquals(0.00076, catalog.tariffs["a"]?.base?.read)
        assertEquals(272000L, catalog.tariffs["a-r1"]?.threshold)
        assertEquals(0.009, catalog.tariffs["a-r1"]?.above?.read)
        assertEquals(0.01, catalog.tariffs["a-r1"]?.minimumRub)
    }

    @Test fun fixedPriceDoesNotLookFree() {
        val fixed = catalog.tariff("fixed", null)
        assertEquals(0.23, fixed?.requestRub)
        assertNull(fixed?.base)
    }

    @Test fun accountPriceRespectsPrimaryAndDoesNotMaskExplicitTariff() {
        val account = LamaAccount.parse(ready)
        assertEquals(3.0, catalog.tariff("a", account)?.base?.input)
        assertEquals(6.0, catalog.tariff("a", account.copy(routes = emptyMap()))?.base?.input)
        assertEquals(0.10, catalog.tariff("a", null)?.base?.input)
        assertEquals(1.0, catalog.tariff("a-test-version", null)?.base?.input)
        assertNull(LamaAccount.parse(json("""{"status":"ready","balance":4,"currency":"USD"}""")).routes)
    }

    @Test fun historyAndFreshnessMirrorDesktop() {
        val health = catalog.health.getValue("a-r1")
        assertEquals(listOf("up","down"), health.history["24h"]?.segments)
        assertEquals(LamaStatus.UP, health.status(now + 4_500_000))
        assertEquals(LamaStatus.UNKNOWN, health.status(now + 4_500_001))
        assertEquals(LamaStatus.UNKNOWN, health.status(now - 60_001))
        assertEquals(LamaStatus.UNKNOWN, catalog.health["a-r2"]?.status(now))
        assertEquals(LamaStatus.DOWN, catalog.health["a-r10"]?.status(now))
        assertEquals(LamaStatus.SLOW, health.copy(ttftMs = 30000.0).status(now))
        assertEquals(LamaStatus.SLOW, health.copy(live = "orange").status(now))
        assertEquals(LamaStatus.DOWN, health.copy(live = "red").status(now))
        assertEquals(LamaStatus.UNKNOWN, LamaView(catalog, catalogAt = now).status("a-r1", now + 120001))
    }

    @Test fun disableKeepsRowsAndPreventsEmptyManualSelection() {
        val ids = listOf("r1","r2","r3","r4")
        val auto = LamaOrder.initial(ids, emptyList())
        assertTrue(auto.automatic)
        assertEquals(emptyList<String>(),auto.order)
        val draft = auto.primary("r3").toggle("r1").toggle("r4")
        assertEquals(listOf("r3","r1","r2","r4"),draft.rows)
        assertEquals(listOf("r3","r2"),draft.order)
        assertEquals(draft, LamaOrder.initial(ids,draft.order,draft.rows))
        assertEquals(listOf("r3"),draft.toggle("r2").toggle("r3").order)
        assertEquals(listOf("r2","r3"),draft.move("r2",-2).order)
        assertEquals(ids,LamaOrder.initial(ids,listOf("r9")).active)
    }
}

class LamaStoreTest {
    @get:Rule val folder = TemporaryFolder()
    private var time = Instant.parse("2026-12-28T13:00:00Z").toEpochMilli()
    private var server = "http://localhost:9000"
    private var publicCalls = 0
    private var accountCalls = 0
    private var saveCalls = 0
    private var allowSave = false
    private var offline = false
    private var beforeSave: suspend () -> Unit = {}
    private val store by lazy {
        LamaStore(folder.root, { target, method, input ->
            assertEquals(server,target)
            when (method) {
                "get" -> { accountCalls++; ready }
                "saveRoutes" -> {
                    assertEquals("a",input.str("model"))
                    assertEquals("""["r1","r2"]""",input.a("order").toString())
                    saveCalls++
                    beforeSave()
                    json("""{"saved":$allowSave}""")
                }
                else -> error("unknown RPC")
            }
        }, { server }, { publicCalls++; check(!offline); snapshot }, { time })
    }

    @Test fun concurrentOpenFetchesOnceAndNoPrivateDataIsCached() = runBlocking {
        List(12) { async { store.refresh() } }.awaitAll()
        assertEquals(1, publicCalls)
        assertEquals(1, accountCalls)
        val cache = json(folder.root.listFiles()!!.single().readText())
        assertNotNull(cache["prices"])
        assertNull(cache["models"])
        assertNull(cache["desktop_routes"])
        assertNull(cache["balance"])
        time += 30_000
        store.refresh()
        assertEquals(1, publicCalls)
        assertEquals(2, accountCalls)
    }

    @Test fun failedSaveDoesNotLieAboutOrderAndAccountSwitchInvalidatesEditor() = runBlocking {
        store.refresh()
        val before = store.state.value
        val draft = LamaOrder.initial(before.catalog!!.routes.getValue("a"),listOf("r1","r2"))
        assertFalse(store.save("a",draft,before))
        assertEquals(listOf("r2"), store.state.value.account?.routes?.get("a"))
        allowSave = true
        assertTrue(store.save("a",draft,before))
        assertEquals(draft.order,store.state.value.account?.routes?.get("a"))
        assertFalse(store.save("a",draft,before))
        val current = store.state.value
        server = "http://localhost:9001"
        assertFalse(store.save("a",draft,current))
        store.invalidateAccount()
        assertNull(store.state.value.account)
        assertTrue(store.layout("a").isEmpty())
        assertEquals(2,saveCalls)
    }

    @Test fun lateSaveCannotRestoreOldAccount() = runBlocking {
        store.refresh()
        val started = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        beforeSave = { started.complete(Unit); finish.await() }
        allowSave = true
        val before = store.state.value
        val draft = LamaOrder.initial(before.catalog!!.routes.getValue("a"),listOf("r1","r2"))
        val task = async { store.save("a",draft,before) }
        started.await()
        store.invalidateAccount()
        finish.complete(Unit)
        assertFalse(task.await())
        assertNull(store.state.value.account)
    }

    @Test fun stalePricesRemainReadableButCannotAuthorizeAnOrderChange() = runBlocking {
        store.refresh()
        allowSave = true
        val initial = store.state.value
        val draft = LamaOrder.initial(initial.catalog!!.routes.getValue("a"),listOf("r1","r2"))
        offline = true
        time += 61_000
        store.refresh()
        assertFalse(store.save("a",draft,initial))
        assertEquals(0,saveCalls)
        offline = false
        store.refresh(force = true)
        assertTrue(store.save("a",draft,initial))
        assertEquals(1,saveCalls)
    }

    @Test fun outagePreservesOnlyFreshPrices() = runBlocking {
        store.refresh()
        offline = true
        time += 61_000
        store.refresh()
        assertEquals(LamaStatus.UNKNOWN,store.state.value.status("a-r1",time))
        assertNotNull(store.state.value.catalog)
        time += 900_000
        store.refresh()
        assertNull(store.state.value.catalog)
    }
}
