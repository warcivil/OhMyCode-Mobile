package ai.antigem.data.local

import android.content.Context
import android.os.Build
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import java.io.File
import java.security.MessageDigest

/** Only the signed APK supplies the local engine. A failed upgrade leaves the old launcher intact. */
internal object OhMyCodeRuntime {
    fun launcher(context: Context) = File(context.noBackupFilesDir, "ohmycode/launch")

    private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }

    private fun sha256(file: File): String {
        val hash = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val bytes = ByteArray(65536)
            while (true) {
                val n = input.read(bytes)
                if (n < 0) break
                hash.update(bytes, 0, n)
            }
        }
        return hash.digest().hex()
    }

    @Synchronized
    fun ensure(context: Context) {
        val launcher = launcher(context)
        val root = checkNotNull(launcher.parentFile)
        val manifest = context.assets.open("ohmycode/manifest").bufferedReader().use { it.readText() }
        val version = MessageDigest.getInstance("SHA-256").digest(manifest.toByteArray()).hex()
        val bundle = File(root, version)
        val files = manifest.lineSequence().filter { it.isNotBlank() }.map {
            val name = it.substringAfter(' ')
            require(name == "opencode.mjs" || (name.startsWith("assets/") && name.endsWith(".wasm") && ".." !in name))
            name to it.substringBefore(' ')
        }.toMap()
        require("opencode.mjs" in files && files.size > 1)
        for ((name, hash) in files) {
            val target = File(bundle, name)
            if (target.isFile && sha256(target) == hash) continue
            val dir = checkNotNull(target.parentFile)
            dir.mkdirs()
            val temp = File.createTempFile("core", ".tmp", dir)
            try {
                context.assets.open("ohmycode/$name").use { src ->
                    temp.outputStream().use { out -> src.copyTo(out) }
                }
                check(sha256(temp) == hash) { "OhMyCode asset integrity check failed" }
                check(temp.renameTo(target))
            } finally {
                temp.delete()
            }
        }
        val bin = LocalEnvironmentManager.getBinDir(context)
        val node = File(bin, "node")
        val script = """
            |#!/system/bin/sh
            |export OPENCODE_DISABLE_AUTOUPDATE=1
            |export OPENCODE_CONFIG_CONTENT='{"enabled_providers":["ohmylama"]}'
            |exec "$node" --disable-warning=ExperimentalWarning "$bundle/opencode.mjs" "$@"
        """.trimMargin() + "\n"
        if (!launcher.canExecute() || launcher.readText() != script) {
            val temp = File.createTempFile("launcher", ".tmp", root)
            try {
                temp.writeText(script)
                check(temp.setExecutable(true, true) && temp.renameTo(launcher))
            } finally {
                temp.delete()
            }
        }
        // The link follows atomic launcher upgrades and never overwrites a user's command,
        // even if an existing symlink is broken. Chat does not depend on this shortcut.
        if (bin.isDirectory) {
            try {
                val command = File(bin, "ohmycode")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    java.nio.file.Files.createSymbolicLink(command.toPath(), launcher.toPath())
                } else {
                    Os.symlink(launcher.absolutePath, command.absolutePath)
                }
            } catch (_: java.nio.file.FileAlreadyExistsException) {
                // Leave existing commands alone, including dangling links.
            } catch (e: java.io.IOException) {
                android.util.Log.w("OhMyCode", "Cannot link the terminal command", e)
            } catch (e: ErrnoException) {
                if (e.errno != OsConstants.EEXIST) {
                    android.util.Log.w("OhMyCode", "Cannot link the terminal command", e)
                }
            }
        }
    }
}
