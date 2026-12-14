package dev.boltnative.game

import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.system.Os
import android.util.Log
import android.view.Display
import android.view.WindowManager
import dev.boltnative.Bolt
import dev.boltnative.companion.CompanionPresentation
import dev.boltnative.perf.ThermalGovernor
import org.libsdl.app.SDLActivity

/**
 * Hosts one engine in the ":game" process: SDL3's activity around lib<engine>.so, whose SDL_main is
 * the engine's main. Every engine Bolt runs is an SDL app (OpenGOAL and OpenRAC use SDL3; SDL2
 * engines link sdl2-compat over the same SDL3), so one activity serves all of them.
 *
 * Contract (built by LaunchPlanner, same shape as OpenRAC's GameActivity):
 *   EXTRA_LIBRARY     engine library without lib/.so
 *   EXTRA_ARGUMENTS   the engine's command line
 *   EXTRA_ENVIRONMENT NAME=VALUE pairs set before the library is loaded
 *
 * Around the engine it runs Bolt's services: thermal governor (ADPF policy, frame cap), refresh
 * rate matched to the target fps (a 120 Hz panel left at 120 Hz burns battery for nothing in a
 * 30/60 fps game), sustained performance mode, crash guard, and the companion on the Thor's
 * bottom screen.
 */
class EngineActivity : SDLActivity() {

    private var library = "main"
    private var arguments: Array<String> = emptyArray()
    private var gameId = ""
    private var driver = "system"
    private var startedAt = 0L
    private var settled = false
    private var governor: ThermalGovernor? = null
    private var companion: CompanionPresentation? = null
    private val ui = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        Bolt.init(applicationContext)
        intent.getStringExtra(EXTRA_LIBRARY)?.takeIf { LIBRARY_NAME.matches(it) }?.let { library = it }
        arguments = intent.getStringArrayExtra(EXTRA_ARGUMENTS) ?: emptyArray()
        gameId = intent.getStringExtra(EXTRA_GAME).orEmpty()
        driver = intent.getStringExtra(EXTRA_DRIVER) ?: "system"
        // The environment must be in place before SDL loads the engine library in super.onCreate.
        intent.getStringArrayExtra(EXTRA_ENVIRONMENT)?.forEach { pair ->
            val eq = pair.indexOf('=')
            if (eq > 0) runCatching { Os.setenv(pair.substring(0, eq), pair.substring(eq + 1), true) }
        }
        super.onCreate(savedInstanceState)
        if (SDLActivity.mBrokenLibraries) return

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val profile = intent.getStringExtra(EXTRA_PROFILE) ?: "balanced"
        val targetFps = (System.getenv("BOLT_TARGET_FPS") ?: "60").toIntOrNull() ?: 60
        matchRefreshRate(targetFps)
        val pm = getSystemService(PowerManager::class.java)
        if (profile != "performance" && pm.isSustainedPerformanceModeSupported) {
            window.setSustainedPerformanceMode(true)
        }
        governor = ThermalGovernor(this, profile, targetFps).also { it.start() }
        startedAt = System.currentTimeMillis()
        ui.postDelayed({
            settled = true
            CrashGuard(this).markSettled(gameId, driver)
        }, CrashGuard.SETTLE_MS)
        showCompanion()
    }

    /**
     * One engine per process: SDL and the engines keep global state. Starting another game while
     * one runs brings this one back with a reminder instead of corrupting both.
     */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // Back from the in-game menu, a dialog or another app: bars hidden again.
        if (hasFocus) {
            androidx.core.view.WindowInsetsControllerCompat(window, window.decorView).apply {
                hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
                systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        val other = intent.getStringExtra(EXTRA_GAME)
        if (other != null && other != gameId) {
            android.widget.Toast.makeText(this, "Chiudi prima il gioco in corso", android.widget.Toast.LENGTH_LONG).show()
        }
    }

    override fun getLibraries(): Array<String> = arrayOf("c++_shared", "SDL3", "boltcore", library)

    override fun getArguments(): Array<String> = arguments

    override fun onDestroy() {
        governor?.stop()
        companion?.dismiss()
        if (!settled) CrashGuard(this).markCleanExit(gameId)
        if (startedAt > 0 && gameId.isNotEmpty()) {
            val minutes = (System.currentTimeMillis() - startedAt) / 60_000
            Bolt.library.update(gameId) { it.copy(lastPlayedMs = System.currentTimeMillis(), playMinutes = it.playMinutes + minutes) }
        }
        super.onDestroy()
    }

    /** Picks the display mode whose refresh rate is the smallest multiple of the target fps. */
    private fun matchRefreshRate(targetFps: Int) {
        val d = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) display else windowManager.defaultDisplay
        d ?: return
        val cur = d.mode
        val modes = d.supportedModes.filter {
            it.physicalWidth == cur.physicalWidth && it.physicalHeight == cur.physicalHeight
        }
        val best = modes
            .filter { m -> val r = Math.round(m.refreshRate); r >= targetFps && r % targetFps == 0 }
            .minByOrNull { it.refreshRate } ?: return
        window.attributes = window.attributes.apply { preferredDisplayModeId = best.modeId }
        Log.i(TAG, "refresh rate ${best.refreshRate} Hz for $targetFps fps")
    }

    /** The AYN Thor's bottom screen shows up as a presentation display. */
    private fun showCompanion() {
        val companionId = intent.getStringExtra(EXTRA_COMPANION) ?: return
        val telemetry = intent.getStringExtra(EXTRA_TELEMETRY) ?: return
        val dm = getSystemService(DisplayManager::class.java)
        val second: Display = dm.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION).firstOrNull() ?: return
        companion = CompanionPresentation(this, second, companionId, telemetry) { governor?.status() }
            .also { runCatching { it.show() }.onFailure { e -> Log.w(TAG, "companion: ${e.message}") } }
    }

    companion object {
        private const val TAG = "BoltEngine"
        const val EXTRA_GAME = "dev.boltnative.GAME"
        const val EXTRA_LIBRARY = "dev.boltnative.LIBRARY"
        const val EXTRA_ARGUMENTS = "dev.boltnative.ARGUMENTS"
        const val EXTRA_ENVIRONMENT = "dev.boltnative.ENVIRONMENT"
        const val EXTRA_DRIVER = "dev.boltnative.DRIVER"
        const val EXTRA_PROFILE = "dev.boltnative.PROFILE"
        const val EXTRA_COMPANION = "dev.boltnative.COMPANION"
        const val EXTRA_TELEMETRY = "dev.boltnative.TELEMETRY"

        /** Only Bolt's engine libraries, never an arbitrary name from an Intent. */
        private val LIBRARY_NAME = Regex("(bolt|openrac)-[a-z0-9-]+")
    }
}
