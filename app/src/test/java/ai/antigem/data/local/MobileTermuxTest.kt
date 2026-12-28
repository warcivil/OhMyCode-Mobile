package ai.antigem.data.local

import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MobileTermuxTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun appIdFitsBinaryRelocation() {
        val original = "/data/data/com.termux/files/usr/bin/sh".toByteArray()
        val patched = TermuxRelocation.rewrite(original.copyOf(), "ru.omc.app")
        assertEquals(original.size, patched.size)
        assertEquals("/data/data/ru.omc.app/files/usr/bin/sh", patched.toString(Charsets.UTF_8))
    }

    @Test fun pipedTextAndArgumentsStayIntactWithBothShells() {
        val dir = folder.root
        val script = File(dir, "termux-api")
        script.writeText(LocalEnvironmentManager.termuxApiDispatcherScript("ru.omc.app", false, false))
        val am = File(dir, "am")
        am.writeText("#!/bin/sh\nprintf '%s\\000' \"$@\" > \"$" + "TMPDIR/args\"\n")
        assertTrue(am.setExecutable(true))
        val input = "two words * 'quotes'\nsecond line"
        for (shell in listOf("sh", "bash")) {
            val process = ProcessBuilder(shell, script.absolutePath, "Toast", "--es", "title", "test title").apply {
                environment()["TMPDIR"] = dir.absolutePath
                environment()["PATH"] = dir.absolutePath + ":" + System.getenv("PATH")
            }.start()
            process.outputStream.bufferedWriter().use { it.write(input) }
            assertEquals(0, process.waitFor())
            val args = File(dir, "args").readText().trimEnd('\u0000').split('\u0000')
            assertTrue("ru.omc.app/ai.antigem.data.receiver.TermuxApiReceiver" in args)
            assertEquals(listOf("--es","text",input,"--es","message",input,"--es","content",input,
                "--es","title","test title"),args.takeLast(12))
        }
    }
}
