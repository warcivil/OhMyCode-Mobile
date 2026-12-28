package ai.antigem.data.agent.opencode

import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class LamaExperienceTest {
    @Test fun recentChoicesHaveOneRowEachAndHiddenModelsStayHidden() {
        val ids = (1..7).map { "ohmylama/model-$it" }
        val recent = recentLamaModels(listOf("", "foreign/key", "ohmylama/", ids[3], ids[3]) + ids)
        assertEquals(listOf(ids[3], ids[0], ids[1], ids[2], ids[4]), recent)
        val visible = ids.filterNot { it == ids[0] }
        val result = lamaModelGroups(visible, recent, { it }, { "LAMA" })
        assertEquals(listOf(ids[3], ids[1], ids[2], ids[4]), result.first().second)
        assertNull(result.first().first)
        assertEquals(visible.sorted(), result.flatMap { it.second }.sorted())
        assertEquals(visible, lamaModelGroups(visible, emptyList(), { it }, { "LAMA" }).single().second)
    }

    @Test fun deviceSignInRequiresOfficialUrlAndSupportsAllLetterCodes() {
        val url = "https://ohmylama.ru/desktop/connect#code=" + "a".repeat(43)
        val a = OpenCodeAuth.Attempt("id", url, "Подтвердите вход на ohmylama.ru. Код: ABCDEF", "auto", false, null)
        assertEquals("ABCDEF", a.userCode)
        assertTrue(OpenCodeAuth.validLamaAttempt(a))
        assertTrue(OpenCodeAuth.validLamaAttempt(a.copy(instructions = "Код: 00ABCD")))
        assertFalse(OpenCodeAuth.validLamaAttempt(a.copy(url = url.replace(".ru/", ".ru.invalid/"))))
        assertFalse(OpenCodeAuth.validLamaAttempt(a.copy(url = "http" + url.drop(5))))
        assertFalse(OpenCodeAuth.validLamaAttempt(a.copy(instructions = "Код: 00ABCDX")))
        assertFalse(OpenCodeAuth.validLamaAttempt(a.copy(url = url.dropLast(1))))
    }

    @Test fun distinguishesProviderFailures() {
        fun classify(status: Int, type: String = "provider.api", message: String = "") = lamaFailure(buildJsonObject {
            put("status", status); put("type", type); put("message", message)
        })
        assertEquals(LamaFailure.AUTH, classify(401))
        assertEquals(LamaFailure.BLOCKED, classify(403))
        assertNull(classify(403, "provider.content-filter"))
        assertNull(classify(402, "tool.failed"))
        assertEquals(LamaFailure.LIMIT, classify(429))
        assertEquals(LamaFailure.CONTEXT, classify(400, message = "Maximum context length"))
        assertEquals(LamaFailure.UNAVAILABLE, classify(503))
        assertEquals(LamaFailure.CONNECTION, classify(504, "provider.timeout"))
        assertNull(classify(400, message = "link expired"))
    }

    @Test fun balanceActionSurvivesFailureBeforeFirstTokenAndOmitsRawHttpBody() {
        val transcript = OpenCodeTranscript("ses_a")
        val event = buildJsonObject {
            put("sessionID", "ses_a")
            putJsonObject("error") {
                put("type", "provider.api")
                putJsonObject("response") { put("body", """{"error":{"code":"insufficient_balance","message":"private response"}}""") }
            }
        }
        transcript.apply("session.execution.failed", event)
        val card = transcript.toChatMessages("ses_a").single().content
        assertTrue(card.contains("lama_balance"))
        assertFalse(card.contains("private response"))
    }
}
