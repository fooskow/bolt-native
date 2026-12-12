package dev.boltnative.game

import android.content.Context
import org.json.JSONObject
import java.io.File

/**
 * Detects a game that died during startup and makes the next launch safer.
 *
 * The launcher writes a marker before starting a game; the game process clears it once the game
 * has been running for [SETTLE_MS] (well past driver init and the first frames). If the marker is
 * still there at the next launch, that start crashed: when it used a driver other than the last
 * one known to start this game, Bolt falls back to the known-good one and says so.
 * Plain files, because the launcher and the ":game" process share no memory.
 */
class CrashGuard(context: Context) {
    private val dir = File(context.filesDir, "crashguard").apply { mkdirs() }

    data class Verdict(val crashed: Boolean, val crashedDriver: String?, val fallbackDriver: String?)

    private fun marker(gameId: String) = File(dir, "$gameId.starting")
    private fun good(gameId: String) = File(dir, "$gameId.good")

    /** Called by the launcher before starting. `driver` = package id or "system". */
    fun beforeLaunch(gameId: String, driver: String): Verdict {
        val m = marker(gameId)
        val verdict = if (m.exists()) {
            val crashedWith = runCatching { JSONObject(m.readText()).optString("driver") }.getOrNull()
            val lastGood = lastGoodDriver(gameId)
            Verdict(true, crashedWith, lastGood?.takeIf { it != crashedWith })
        } else Verdict(false, null, null)
        m.writeText(JSONObject().put("driver", driver).put("at", System.currentTimeMillis()).toString())
        return verdict
    }

    /** Called from the game process once it has run for SETTLE_MS. */
    fun markSettled(gameId: String, driver: String) {
        marker(gameId).delete()
        good(gameId).writeText(driver)
    }

    /** Called when the game ends normally before settling (the player quit from the title). */
    fun markCleanExit(gameId: String) {
        marker(gameId).delete()
    }

    fun lastGoodDriver(gameId: String): String? = good(gameId).takeIf { it.exists() }?.readText()?.trim()

    companion object {
        const val SETTLE_MS = 20_000L
    }
}
