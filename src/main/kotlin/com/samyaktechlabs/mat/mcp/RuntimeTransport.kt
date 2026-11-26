package com.samyaktechlabs.mat.mcp

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*

internal class RuntimeBridgeException(message: String) : Exception(message)
internal data class CommandOutput(val exitCode: Int, val output: String)
internal fun interface CommandRunner { suspend fun run(arguments: List<String>): CommandOutput }

/** No host shell. Both output streams share one bound; cancellation always reaps the child. */
internal class BoundedCommandRunner(
    private val timeoutMillis: Long = 25_000,
    private val maxOutputBytes: Int = 384 * 1024,
) : CommandRunner {
    override suspend fun run(arguments: List<String>): CommandOutput = withContext(Dispatchers.IO) {
        val process = try { ProcessBuilder(arguments).redirectErrorStream(true).start() }
        catch (_: IOException) { throw RuntimeBridgeException("Cannot start ADB. Check its installation and executable permissions.") }
        try {
            coroutineScope {
                val reader = async(Dispatchers.IO) {
                    val output = ByteArrayOutputStream()
                    process.inputStream.use { input ->
                        val buffer = ByteArray(4096)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            if (output.size() + count > maxOutputBytes) {
                                process.destroyForcibly()
                                throw RuntimeBridgeException("ADB output exceeded the safety limit.")
                            }
                            output.write(buffer, 0, count)
                        }
                    }
                    output.toString(Charsets.UTF_8)
                }
                try {
                    withTimeout(timeoutMillis) {
                        while (!process.waitFor(25, TimeUnit.MILLISECONDS)) ensureActive()
                        CommandOutput(process.exitValue(), reader.await())
                    }
                } catch (_: TimeoutCancellationException) {
                    throw RuntimeBridgeException("ADB timed out. Check the connected MAT app.")
                } finally {
                    // Unblock a reader before coroutineScope waits for its cancellation.
                    process.descendants().forEach { it.destroyForcibly() }
                    process.destroyForcibly()
                    process.waitFor(1, TimeUnit.SECONDS)
                    process.inputStream.close()
                }
            }
        } finally {
            process.destroyForcibly()
        }
    }
}

internal fun discoverAdb(environment: Map<String, String> = System.getenv()): String {
    environment["MAT_ADB_PATH"]?.let { explicit ->
        val file = File(explicit)
        if (file.isFile && file.canExecute()) return file.absolutePath
        throw RuntimeBridgeException("MAT_ADB_PATH must point to an executable adb file.")
    }
    val candidates = buildList {
        listOf("ANDROID_HOME", "ANDROID_SDK_ROOT").forEach { key -> environment[key]?.let { add(File(it, "platform-tools/adb")) } }
        environment["PATH"]?.split(File.pathSeparator)?.filter { it.isNotBlank() }?.forEach { add(File(it, "adb")) }
        add(File(System.getProperty("user.home"), "Library/Android/sdk/platform-tools/adb"))
    }
    return candidates.firstOrNull { it.isFile && it.canExecute() }?.absolutePath
        ?: throw RuntimeBridgeException("ADB not found. Set MAT_ADB_PATH or install Android SDK platform-tools.")
}
