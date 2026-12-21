package io.github.adamstottdev.tvspotlight

import android.content.Context
import dadb.AdbKeyPair
import dadb.Dadb
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

/**
 * Runs a shell command through the TV's own adb, over network debugging on this device.
 * The first time, the TV asks "Allow network debugging?" for TV Spotlight's key: choose
 * "Always allow". Only works while network debugging is on in Developer options.
 */
object SelfAdb {

    private const val HOST = "127.0.0.1"
    private const val PORT = 5555
    private const val TIMEOUT_MS = 60_000L

    sealed class Result {
        data class Ok(val output: String) : Result()
        data class Failed(val reason: String) : Result()
    }

    suspend fun shell(context: Context, command: String): Result = withContext(Dispatchers.IO) {
        val outcome = withTimeoutOrNull(TIMEOUT_MS) {
            try {
                Dadb.create(HOST, PORT, keyPair(context)).use { adb ->
                    val response = adb.shell(command)
                    if (response.exitCode == 0) Result.Ok(response.allOutput)
                    else Result.Failed(response.allOutput.trim().ifEmpty { "exit code ${response.exitCode}" })
                }
            } catch (e: Exception) {
                Result.Failed(e.message ?: e.javaClass.simpleName)
            }
        }
        outcome ?: Result.Failed("No answer from the TV's adb. Was the debugging prompt allowed?")
    }

    private fun keyPair(context: Context): AdbKeyPair {
        val dir = File(context.filesDir, "adb").apply { mkdirs() }
        val private = File(dir, "adbkey")
        val public = File(dir, "adbkey.pub")
        if (!private.exists() || !public.exists()) AdbKeyPair.generate(private, public)
        return AdbKeyPair.read(private, public)
    }
}
