package dev.boltnative.ingame

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Handler
import android.os.HandlerThread
import android.view.KeyEvent
import android.view.PixelCopy
import android.view.SurfaceView
import java.io.File

/**
 * The in-game menu, opened with the Thor's Back key in every game (Bolt's engines and SafeHouse's
 * Sly games), as in Peanuts Native: called first from SDLActivity.dispatchKeyEvent (patched at build
 * time, scripts/patch_sdl_java.py), it takes a snapshot of the game's surface and opens the menu as
 * a translucent activity in the game's own process and task, so the game activity pauses (SDL stops
 * its loop and audio) until the menu closes.
 */
object InGameMenu {
    /** Written by Bolt before each launch: the game now running (LaunchPlanner.applyOptions). */
    const val ACTIVE_GAME_FILE = "bolt-active-game.txt"

    /** The snapshot taken when Back was pressed, for the menu's preview and "Salva screenshot". */
    @Volatile var snapshot: Bitmap? = null

    private val gameActivities = setOf(
        "dev.boltnative.game.EngineActivity",
        "org.safehouse.android.GameActivity",
        "org.safehouse.android.FlatGameActivity",
    )

    private var downAt = 0L

    /** Bolt's game activities, which SDL keeps in immersive full screen (patched window style). */
    @JvmStatic
    fun isGameActivity(context: Any?): Boolean = context != null && context.javaClass.name in gameActivities

    /** True when the event was the menu's (consumed). */
    @JvmStatic
    fun handle(activity: Activity, surface: SurfaceView?, event: KeyEvent): Boolean {
        if (event.keyCode != KeyEvent.KEYCODE_BACK) return false
        // A pad's B that no one handled comes back as a fallback Back: never the menu.
        if (event.flags and KeyEvent.FLAG_FALLBACK != 0) return false
        if (activity.javaClass.name !in gameActivities) return false
        when (event.action) {
            KeyEvent.ACTION_DOWN -> if (event.repeatCount == 0) downAt = event.eventTime
            KeyEvent.ACTION_UP -> if (!event.isCanceled && downAt != 0L) {
                downAt = 0L
                open(activity, surface)
            }
        }
        return true
    }

    private fun open(activity: Activity, surface: SurfaceView?) {
        val start = Runnable {
            val menu = if (activity.javaClass.name.startsWith("org.safehouse")) SafeHouseMenuActivity::class.java
            else GameMenuActivity::class.java
            activity.startActivity(Intent(activity, menu).putExtra(InGameMenuActivity.EXTRA_GAME, activeGame(activity)))
            activity.overridePendingTransition(android.R.anim.fade_in, 0)
        }
        snapshot = null
        val holder = surface?.holder?.surface
        if (surface == null || holder == null || !holder.isValid || surface.width <= 0 || surface.height <= 0) {
            start.run(); return
        }
        val bmp = runCatching { Bitmap.createBitmap(surface.width, surface.height, Bitmap.Config.ARGB_8888) }.getOrNull()
            ?: run { start.run(); return }
        val thread = HandlerThread("bolt-snapshot").apply { start() }
        runCatching {
            PixelCopy.request(surface, bmp, { result ->
                if (result == PixelCopy.SUCCESS) snapshot = bmp
                thread.quitSafely()
                activity.runOnUiThread(start)
            }, Handler(thread.looper))
        }.onFailure { thread.quitSafely(); start.run() }
    }

    fun activeGame(context: Context): String? =
        runCatching { File(context.filesDir, ACTIVE_GAME_FILE).readText().trim().ifEmpty { null } }.getOrNull()

    fun writeActiveGame(context: Context, gameId: String) {
        runCatching { File(context.filesDir, ACTIVE_GAME_FILE).writeText(gameId) }
    }
}
