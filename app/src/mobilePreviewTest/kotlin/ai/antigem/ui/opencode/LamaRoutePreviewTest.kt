package ai.antigem.ui.opencode

import ai.antigem.data.agent.opencode.*
import android.app.Application
import android.graphics.Bitmap
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import android.graphics.Canvas
import androidx.compose.ui.graphics.Color
import org.robolectric.shadows.ShadowDialog
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import java.io.File
import kotlinx.serialization.json.*
import kotlinx.coroutines.runBlocking
import androidx.compose.runtime.collectAsState
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode

/** Real Compose sheet with deterministic billing and health. No account or network is needed. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
@Config(application = Application::class, sdk = [37], qualifiers = "ru-rRU-w390dp-h844dp-xhdpi")
class LamaRoutePreviewTest {
    @get:Rule val rule = createComposeRule()
    @get:Rule val folder = org.junit.rules.TemporaryFolder()
    private var dismissed = false
    @Volatile private var order: String? = null
    @Volatile private var offline = false
    @Volatile private var accepted = true
    private lateinit var store: LamaStore

    private fun render(count: Int, dark: Boolean = true, scale: Float = 1f, readOnly: Boolean = false) {
        val model = "gpt-6.3-astra"
        val ids = (1..count).map { "r$it" }
        val now = 1798462800000L
        val snapshot = buildJsonObject {
            put("unit","USD/1M tokens")
            put("usd_rub_rate", 88.0)
            putJsonObject("routes") { putJsonObject(model) { ids.forEach { put(it,"$model-$it") } } }
            putJsonObject("prices") {
                ids.forEach { putJsonArray("$model-$it") {
                    add(0.44); add(2.18); add(0.00076); add(0.44); add(0.44)
                } }
            }
            putJsonObject("minimum_rub") { ids.forEach { put("$model-$it",0.01) } }
            putJsonObject("long_context") {
                ids.forEach { putJsonObject("$model-$it") {
                    put("input_tokens_above",272000); put("input",0.87); put("output",3.27)
                    put("cache_read",0.09); put("cache_write_5m",0.87)
                } }
            }
            putJsonObject("models") {
                putJsonObject(model) {
                    put("checked_at",java.time.Instant.ofEpochMilli(now-85000).toString())
                    put("is_up",true)
                    put("ttft_ms",2240.0)
                    putJsonObject("providers") {
                        ids.forEach { id -> putJsonObject(id) {
                            put("checked_at", java.time.Instant.ofEpochMilli(now - 85000).toString())
                            put("is_up", id != "r1" || count == 1)
                            if (id != "r1") put("ttft_ms",1980.0)
                            putJsonObject("history") {
                                listOf("24h","7d","30d").forEach { period -> putJsonObject(period) {
                                    put("availability_pct",79.17)
                                    putJsonArray("segments") { repeat(24) {
                                        add(buildJsonObject { put("total", 3); put("state",if (it % 5 == 0) "down" else "up") })
                                    } }
                                } }
                            }
                        } }
                    }
                }
            }
        }
        store = LamaStore(folder.root, { _, method, input ->
            check(!offline)
            buildJsonObject {
                if (method == "saveRoutes") {
                    order = input["order"].toString()
                    put("saved",accepted)
                } else {
                    put("status","ready")
                    put("currency","RUB")
                    put("balance",120.0)
                    if (!readOnly) putJsonObject("desktop_routes") {}
                }
            }
        }, { "local" }, { snapshot }, { now })
        runBlocking { store.refresh() }
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, scale)) {
                MaterialTheme(colorScheme = if (dark) darkColorScheme(primary = Color(0xFFB8BBFF)) else lightColorScheme()) {
                    LamaRouteSheet(model, store, store.state.collectAsState().value, now, { dismissed = true }, {})
                }
            }
        }
        rule.waitForIdle()
    }

    private fun capture(name: String) {
        val dir = File(requireNotNull(System.getProperty("omc.preview"))).apply { mkdirs() }
        rule.waitForIdle()
        // PixelCopy on Robolectric can return an empty surface for a dialog. Draw its actual window.
        val image = rule.runOnIdle {
            val root = requireNotNull(ShadowDialog.getLatestDialog().window).decorView
            Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888).also { root.draw(Canvas(it)) }
        }
        val colors = mutableSetOf<Int>()
        for (x in 0 until image.width step 5) for (y in 0 until image.height step 5) colors += image.getPixel(x,y)
        assertTrue("Empty preview: $name", colors.size > 20)
        File(dir,"$name.png").outputStream().use { assertTrue(image.compress(Bitmap.CompressFormat.PNG,100,it)) }
    }

    @Test fun freshSnapshotBetweenTicksAndPartialHealth() {
        val active = listOf("r1", "r2")
        val checked = 100_000L
        val rows = mapOf("a-r1" to LamaHealth(checked, true), "a-r2" to LamaHealth(checked, false))
        val catalog = LamaCatalog(emptyMap(), mapOf("a" to active), rows, 100.0)
        val view = LamaView(catalog = catalog, catalogAt = checked)
        val now = view.routeTime(checked - 10_000) { checked + 100 }
        assertEquals("1/2", view.availability("a", active, now).compact)
        assertEquals("0/1", view.availability("a", listOf("r2"), now).compact)
        val partial = view.copy(catalog = catalog.copy(health = rows - "a-r2"))
        val availability = partial.availability("a", active, now)
        assertEquals("· 2", availability.compact)
        assertEquals(2, view.availability("a", active, checked + 120_001).unknown)
        assertEquals(2, view.copy(catalogFailed = true).availability("a", active, now).unknown)
        rule.setContent { androidx.compose.material3.Text(availability.description()) }
        rule.onNodeWithText("Доступно 1 · Нет данных 1").assertIsDisplayed()
    }

    @Test fun fourRoutes() {
        render(4)
        rule.onNodeWithText("Автоматически").assertIsSelected()
        rule.onNodeWithText("Доступно 3/4").assertIsDisplayed()
        capture("routes")
        rule.onNodeWithText("Мой порядок").performClick().assertIsSelected()
        rule.onNodeWithContentDescription("Включить Route-1").performScrollTo().performClick()
        rule.onNodeWithText("Route-1 · Выключен").assertExists()
        rule.onNodeWithText("Route-2 · Основной").assertExists()
        rule.onNodeWithText("Доступно 3/3").assertIsDisplayed()
        rule.onNodeWithText("Route-1 · Выключен").performClick()
        rule.onNodeWithText("Свыше", substring = true).performScrollTo().performClick()
        rule.onAllNodesWithText("0,87", substring = true).assertCountEquals(2)
        capture("manual")
        rule.onNodeWithText("Общий ID").performScrollTo().performClick()
        rule.onNodeWithText("Первый токен за 2,24 с").assertExists()
        rule.onNodeWithText("Отмена").performClick()
        rule.runOnIdle { assertTrue(dismissed); assertNull(order) }
    }

    @Test @Config(qualifiers = "ru-rRU-w320dp-h640dp-xhdpi")
    fun narrow() {
        render(2, dark = false, scale = 1.3f)
        rule.onNodeWithText("Мой порядок").performClick()
        rule.onNodeWithText("Применить").assertIsDisplayed()
        capture("narrow")
    }

    @Test fun restoresDraftAfterNetworkLossAndSavesTheCheckedRoute() {
        render(2)
        rule.onNodeWithText("Мой порядок").performClick()
        rule.onNodeWithContentDescription("Включить Route-1").performClick()
        rule.onNodeWithContentDescription("Включить Route-2").assertIsNotEnabled()
        offline = true
        runBlocking { store.refresh(true) }
        rule.onNodeWithText("Применить").assertIsNotEnabled()
        rule.onNodeWithText("Route-1 · Выключен").assertExists()
        offline = false
        runBlocking { store.refresh(true) }
        rule.onNodeWithText("Применить").assertIsEnabled().performClick()
        rule.waitUntil(5000) { dismissed }
        assertEquals("""["r2"]""", order)
        assertEquals(listOf("r2"), store.state.value.account?.routes?.get("gpt-6.3-astra"))
    }

    @Test fun saveFailureLeavesEditorOpenAndRetryWorks() {
        render(4)
        accepted = false
        rule.onNodeWithText("Мой порядок").performClick()
        rule.onNodeWithContentDescription("Опустить Route-1").performClick()
        rule.onNodeWithText("Применить").performClick()
        rule.waitUntil(5000) { rule.onAllNodesWithText("Не удалось сохранить",substring = true).fetchSemanticsNodes().isNotEmpty() }
        assertFalse(dismissed)
        assertEquals("""["r2","r1","r3","r4"]""", order)
        assertEquals(emptyMap<String,List<String>>(),store.state.value.account?.routes)
        accepted = true
        rule.onNodeWithText("Применить").performClick()
        rule.waitUntil(5000) { dismissed }
    }

    @Test fun oneRouteNeedsNoPicker() {
        render(1)
        rule.onNodeWithText("Мой порядок").assertDoesNotExist()
        rule.onNodeWithText("Готово").assertIsDisplayed()
        rule.onNodeWithText("0,00076", substring = true).assertExists()
        assertEquals(3,rule.onAllNodesWithText("Замеров 72").fetchSemanticsNodes().size)
        capture("rate")
    }

    @Test fun accountWithoutRouteSupportCannotEdit() {
        render(2, readOnly = true)
        rule.onNodeWithText("Мой порядок").assertIsNotEnabled()
        rule.onNodeWithText("Сделать основным").assertDoesNotExist()
        rule.onNodeWithText("Применить").assertDoesNotExist()
    }
}
