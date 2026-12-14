package dev.boltnative.ingame

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import java.io.File

/**
 * A game left paused behind Bolt from the in-game menu ("Torna a Bolt"): the library offers to
 * resume it while its process is alive.
 */
object PausedGame {
    private const val FILE = "bolt-paused-game.txt"

    fun mark(context: Context, gameId: String, menuClass: String) {
        val process = if (menuClass.endsWith("SafeHouseMenuActivity")) ":sh_game" else ":game"
        runCatching { File(context.filesDir, FILE).writeText("$gameId\n$process\n") }
    }

    fun clear(context: Context) {
        File(context.filesDir, FILE).delete()
    }

    /** The paused game's id, if its process is still running. */
    fun current(context: Context): String? {
        val lines = runCatching { File(context.filesDir, FILE).readLines() }.getOrNull() ?: return null
        val id = lines.getOrNull(0)?.trim().orEmpty().ifEmpty { return null }
        val process = context.packageName + lines.getOrNull(1)?.trim().orEmpty()
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val alive = am.runningAppProcesses.orEmpty().any { it.processName == process }
        if (!alive) clear(context)
        return if (alive) id else null
    }

    /** Brings the paused game back (its activity is singleTask: the running instance comes to front). */
    fun resumeIntent(context: Context): Intent? {
        val lines = runCatching { File(context.filesDir, FILE).readLines() }.getOrNull() ?: return null
        val id = lines.getOrNull(0)?.trim() ?: return null
        val sly = lines.getOrNull(1)?.trim() == ":sh_game"
        val i = if (sly) Intent().setClassName(context, "org.safehouse.android.GameActivity")
        else Intent().setClassName(context, "dev.boltnative.game.EngineActivity").putExtra("dev.boltnative.GAME", id)
        return i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
    }
}
