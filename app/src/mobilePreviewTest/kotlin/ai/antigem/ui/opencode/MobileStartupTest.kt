package ai.antigem.ui.opencode

import ai.antigem.R
import ai.antigem.theme.GeminiTheme
import ai.antigem.theme.EtaSurface
import ai.antigem.theme.LocalChatScheme
import ai.antigem.data.agent.opencode.*
import ai.antigem.domain.model.AiModel
import ai.antigem.ui.components.AndroidAgentLogoPainter
import ai.antigem.ui.components.LocalAgentLogoPainter
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ai.antigem.data.agent.MobileAgent
import ai.antigem.data.local.OhMyCodeRuntime
import ai.antigem.data.local.TermuxRelocation
import ai.antigem.domain.model.AgentKind
import ai.antigem.i18n.LanguageManager
import ai.antigem.ui.onboarding.*
import ai.antigem.ui.settings.SettingsSection
import ai.antigem.data.local.LocalInstallerState
import ai.antigem.data.preferences.AuthPreferences
import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.material3.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
@Config(application = Application::class, sdk = [37], qualifiers = "ru-rRU-w390dp-h844dp-xhdpi")
class MobileStartupTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Test fun welcomeUsesLocalRussianOnFirstStart() {
        LanguageManager.init(rule.activity)
        assertEquals("ru", LanguageManager.currentId)
        var next = false
        rule.setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Color(0xFFB8BBFF))) {
                Surface { WelcomeStep(null, {}, {}, { next = true }) }
            }
        }
        rule.onNodeWithText("OhMyCode Mobile").assertIsDisplayed()
        rule.onNodeWithText("OhMyCode уже встроен").assertIsDisplayed()
        rule.onNodeWithText("Начать").assertIsDisplayed()
        capture("welcome")
        rule.onNodeWithText("Начать").performClick()
        assertTrue(next)
    }

    @Test fun oldAnalyticsStepResumesAtPermissions() {
        assertEquals(SetupStep.PERMISSIONS, restoredSetupStep("PRIVACY"))
        assertEquals(SetupStep.LOOK, restoredSetupStep("AGENTS"))
        assertEquals(SetupStep.WELCOME, restoredSetupStep(null))
        assertEquals(SetupStep.WELCOME, restoredSetupStep("unknown"))
        for (step in SetupStep.entries) assertEquals(step, restoredSetupStep(step.name))
        assertFalse(SetupStep.entries.any { it.name == "PRIVACY" })
        assertFalse(SettingsSection.entries.any { it.name == "ANALYTICS" })
    }

    private fun russianPage(content: @androidx.compose.runtime.Composable () -> Unit) {
        LanguageManager.init(rule.activity)
        assertTrue(LanguageManager.apply("ru"))
        rule.setContent {
            GeminiTheme(darkTheme = true) {
                EtaSurface(LocalChatScheme.current) {
                    Surface(Modifier.fillMaxSize()) { content() }
                }
            }
        }
    }

    @Test fun permissionsExplainOptionalBatteryAccessInRussian() {
        russianPage { PermissionsStep {} }
        rule.onNodeWithText("Настройте разрешения").assertIsDisplayed()
        rule.onNodeWithText("Работа в фоне без ограничений").assertExists()
        rule.onNodeWithText("Allow").assertDoesNotExist()
        capture("permissions")
    }

    @Test fun packageSelectionAndMirrorAreTranslatedWithoutStartingAnInstall() {
        val prefs = AuthPreferences(rule.activity.applicationContext)
        russianPage { PackageSetupPage(LocalInstallerState.Packages("Termux"), prefs, {}) }
        rule.onNodeWithText("Выберите инструменты").assertIsDisplayed()
        rule.onNodeWithText("Сервер загрузки пакетов").assertIsDisplayed()
        rule.onNodeWithText("Обновить и установить").assertIsDisplayed()
        capture("packages")
    }

    @Test fun lookAndContinueUseBundledRussian() {
        var next = false
        russianPage { LookStep({}, false, {}, false, "", { _, _ -> }) { next = true } }
        rule.onNodeWithText("Оформление").assertIsDisplayed()
        rule.onNodeWithText("Ярлык терминала").assertExists()
        capture("appearance")
        rule.onNodeWithText("Продолжить").performClick()
        assertTrue(next)
    }

    @Test fun safetyCheckStartsInRussian() {
        russianPage { SecurityReviewFlow(mobileString(R.string.omc_setup_continue), {}) }
        rule.onNodeWithText("Безопасная работа с агентом").assertIsDisplayed()
        capture("safety")
        rule.onNodeWithText("Начать проверку").performClick()
        rule.onNodeWithText("Вопрос 1 из", substring = true).assertExists()
        capture("question")
    }

    @Test fun completionOffersChatInRussian() {
        russianPage { DoneStep(FirstSetup.Linux.INSTALLED, false, false, FirstSetup.Safety.PASSED, false) {} }
        rule.onNodeWithText("Всё готово").assertIsDisplayed()
        rule.onNodeWithText("Открыть OhMyCode Mobile").assertIsDisplayed()
        capture("done")
    }

    private fun capture(name: String) {
        rule.waitForIdle()
        val image = rule.runOnIdle {
            val root = rule.activity.window.decorView
            Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888).also { root.draw(Canvas(it)) }
        }
        val dir = File(requireNotNull(System.getProperty("omc.preview"))).apply { mkdirs() }
        File(dir,"$name.png").outputStream().use { assertTrue(image.compress(Bitmap.CompressFormat.PNG,100,it)) }
    }

    @Test fun explicitEnglishOverridesRussianDevice() {
        val ctx = rule.activity.applicationContext
        LanguageManager.init(ctx)
        assertTrue(LanguageManager.apply("en"))
        try {
            rule.setContent { Text(mobileString(R.string.omc_routes), Modifier.padding(40.dp)) }
            rule.onNodeWithText("Routes").assertIsDisplayed()
        } finally {
            LanguageManager.apply("ru")
        }
    }

    @Test fun modelPickerShowsCachedRatesSearchesAndPicksTheCorrectModel() {
        LanguageManager.init(rule.activity)
        assertTrue(LanguageManager.apply("ru"))
        val ids = listOf("gpt-6.3-astra","gpt-6.2-sol","glm-5.3-flash-uncensored","kimi-k3","gemini-3.8-flash","glm-5.4")
        val models = ids.map { AiModel("ohmylama/$it", it, baseName="OhMyLama") }
        val now = System.currentTimeMillis()
        val catalog = LamaCatalog(
            ids.associateWith { id ->
                if (id == ids[2]) LamaTariff(requestRub = 0.23)
                else LamaTariff(LamaRates(0.44, 2.18, 0.00076, 0.44, 0.44))
            },
            mapOf(ids.first() to listOf("r1","r2")),
            ids.associateWith { id -> LamaHealth(now, id!=ids[3]) },
            88.0
        )
        var selected = ""
        var inspected = ""
        rule.setContent {
            CompositionLocalProvider(LocalAgentLogoPainter provides AndroidAgentLogoPainter) {
                MaterialTheme(colorScheme = darkColorScheme(primary = Color(0xFFB8BBFF))) {
                    Surface(Modifier.fillMaxSize()) {
                        LamaModelPanel(models, models[0].id, listOf(models[0].id,models[1].id),
                            LamaView(catalog = catalog, catalogAt = now), false, null, {}, { selected = it }, { inspected = it })
                    }
                }
            }
        }
        rule.onNodeWithText("НЕДАВНИЕ").assertIsDisplayed()
        rule.onNodeWithText("0,23 ₽ за запрос", substring = true).assertIsDisplayed()
        rule.onAllNodesWithText("Кэш 0,00076", substring = true).onFirst().assertIsDisplayed()
        capture("models")
        rule.onNodeWithContentDescription("Тарифы и маршруты для gpt-6.2-sol").performClick()
        assertEquals("gpt-6.2-sol", inspected)
        assertEquals("", selected)
        rule.onNode(hasSetTextAction()).performTextInput(" KIMI ")
        rule.onNodeWithText("НЕДАВНИЕ").assertDoesNotExist()
        rule.onNodeWithText(ids[3]).performClick()
        assertEquals(models[3].id,selected)
    }

    @Test fun restoresChoicesFromPreferencesWithoutRestoringOtherProviders() {
        val ctx = rule.activity.applicationContext
        val prefs = OpenCodePreferences(ctx)
        prefs.setModel("ohmylama/a")
        prefs.setModel("ohmylama/b")
        prefs.setVariant("ohmylama/b", "high")
        val fresh = OpenCodePreferences(ctx)
        assertEquals(listOf("ohmylama/b","ohmylama/a"),fresh.recent.value)
        assertEquals("ohmylama/b",fresh.model.value)
        assertEquals("high",fresh.variantFor("ohmylama/b"))
        assertEquals(setOf(AgentKind.OPENCODE), MobileAgent.enabled)
    }

    @Test fun oldProviderCannotBecomeTheDefaultAfterRestore() {
        val ctx = rule.activity.applicationContext
        ctx.getSharedPreferences("opencode_prefs", 0).edit().putString("model", "other/old").apply()
        val prefs = OpenCodePreferences(ctx)
        assertTrue(prefs.model.value.isEmpty())
        prefs.setModel("ohmylama/valid")
        prefs.setModel("other/old")
        assertEquals("ohmylama/valid", OpenCodePreferences(ctx).model.value)
        prefs.setModel("")
        assertEquals("", OpenCodePreferences(ctx).model.value)
    }

    @Test fun terminalShortcutNeverOverwritesAnExistingCommand() {
        val ctx = rule.activity.applicationContext
        val bin = ai.antigem.data.local.LocalEnvironmentManager.getBinDir(ctx)
        bin.mkdirs()
        val command = java.io.File(bin, "ohmycode")
        OhMyCodeRuntime.ensure(ctx)
        assertEquals(OhMyCodeRuntime.launcher(ctx).canonicalFile, command.canonicalFile)
        assertTrue(command.delete())
        command.writeText("custom")
        OhMyCodeRuntime.ensure(ctx)
        assertEquals("custom", command.readText())
    }

    @Test fun launcherUsesVerifiedPayloadAndRepairsPartialExtraction() {
        val ctx = rule.activity.applicationContext
        assertEquals("ru.omc.app",TermuxRelocation.targetPackage(ctx))
        assertEquals("OhMyCode Mobile",ctx.getString(R.string.app_name))
        OhMyCodeRuntime.ensure(ctx)
        val launcher = OhMyCodeRuntime.launcher(ctx)
        assertTrue(launcher.canExecute())
        val script = launcher.readText()
        assertTrue(script.contains("ohmylama"))
        assertFalse(script.contains("mock-lama"))
        val core = launcher.parentFile!!.walkTopDown().single { it.name=="opencode.mjs" }
        assertTrue(script.contains(core.absolutePath))
        val size = core.length()
        assertTrue(size>1_000_000)
        core.writeText("interrupted")
        launcher.writeText("broken")
        OhMyCodeRuntime.ensure(ctx)
        assertEquals(size, core.length())
        assertEquals(script,launcher.readText())
    }
}
