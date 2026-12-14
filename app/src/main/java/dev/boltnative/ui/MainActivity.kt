package dev.boltnative.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import dev.boltnative.Bolt
import dev.boltnative.audio.AmbientSynth
import dev.boltnative.ui.ps2.BootIntro
import dev.boltnative.ui.ps2.Ps2Background
import dev.boltnative.ui.screens.ButtonMapperScreen
import dev.boltnative.ui.screens.DriversScreen
import dev.boltnative.ui.screens.GameScreen
import dev.boltnative.ui.screens.LibraryScreen
import dev.boltnative.ui.screens.SettingsScreen
import dev.boltnative.ui.theme.BoltTheme
import dev.boltnative.update.UpdateInfo
import dev.boltnative.update.Updater
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private val ambience = AmbientSynth()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Bolt.init(applicationContext)
        // Setup progress is a foreground notification: ask once on Android 13+.
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        Thread({ runCatching { dev.boltnative.build.SetupWorker.reconcile(applicationContext) } }, "bolt-reconcile").start()
        enableEdgeToEdge()
        immersive()
        handleOpen(intent)
        setContent { BoltTheme { BoltApp() } }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        handleOpen(intent)
    }

    private fun handleOpen(i: android.content.Intent?) {
        i?.getStringExtra(EXTRA_OPEN_GAME)?.let { pendingGame.value = it }
        i?.getStringExtra(EXTRA_OPEN_BUTTONS)?.let { pendingButtons.value = it }
    }

    /** Full screen, like a console frontend: status and navigation bars hidden, a swipe shows them for a moment. */
    private fun immersive() {
        androidx.core.view.WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // Dialogs and other apps can bring the bars back: hide them again when Bolt has focus.
        if (hasFocus) immersive()
    }

    companion object {
        /** Opens a game's page (a shortcut whose game is not ready yet). */
        const val EXTRA_OPEN_GAME = "open_game"
        /** Opens a game's button map (the in-game menu's "Mappa tasti"). */
        const val EXTRA_OPEN_BUTTONS = "open_buttons"
        val pendingGame = androidx.compose.runtime.mutableStateOf<String?>(null)
        val pendingButtons = androidx.compose.runtime.mutableStateOf<String?>(null)
    }

    override fun onResume() {
        super.onResume()
        // A game process may have changed the library (play time, settled state).
        Bolt.library.reload()
        if (Bolt.settings.menuAmbience) ambience.start()
    }

    override fun onPause() {
        ambience.stop()
        super.onPause()
    }
}

/** Bumps whenever the library changes, so screens recompose from fresh data. */
@Composable
fun rememberLibraryVersion(): Int {
    var version by remember { mutableIntStateOf(0) }
    DisposableEffect(Unit) {
        val l: () -> Unit = { version++ }
        Bolt.library.addListener(l)
        onDispose { Bolt.library.removeListener(l) }
    }
    return version
}

/**
 * Updates, as in Peanuts Native: once the menus are up, a quiet check of the GitHub releases
 * (at most every 6 hours); an update shows its changelog. The first start after an update shows
 * "Novità" with the notes of the version now running.
 */
@Composable
private fun UpdatePrompts() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val updater = remember { Updater(ctx.applicationContext) }
    var available by remember { mutableStateOf<UpdateInfo?>(null) }
    var whatsNew by remember { mutableStateOf(updater.takeWhatsNew()) }
    LaunchedEffect(Unit) {
        if (updater.startupCheckDue()) {
            val r = withContext(Dispatchers.IO) { updater.check(force = false) }
            if (r is Updater.Check.Available) available = r.info
        }
    }
    whatsNew?.let { (name, notes) -> WhatsNewDialog(name, notes) { whatsNew = null } }
    if (whatsNew == null) available?.let { UpdateDialog(it, updater) { available = null } }
}

@Composable
private fun BoltApp() {
    var booted by rememberSaveable { mutableStateOf(!Bolt.settings.bootAnimation) }
    Crossfade(targetState = booted, label = "boot") { done ->
        if (!done) {
            BootIntro { booted = true }
        } else {
            Box(Modifier.fillMaxSize()) {
                Ps2Background()
                val nav = rememberNavController()
                val open by MainActivity.pendingGame
                val openButtons by MainActivity.pendingButtons
                androidx.compose.runtime.LaunchedEffect(openButtons) {
                    openButtons?.let { nav.navigate("buttons/$it"); MainActivity.pendingButtons.value = null }
                }
                androidx.compose.runtime.LaunchedEffect(open) {
                    open?.let { nav.navigate("game/$it"); MainActivity.pendingGame.value = null }
                }
                NavHost(nav, startDestination = "library") {
                    composable("library") {
                        LibraryScreen(
                            onOpenGame = { nav.navigate("game/$it") },
                            onDrivers = { nav.navigate("drivers") },
                            onSettings = { nav.navigate("settings") },
                        )
                    }
                    composable("game/{id}", arguments = listOf(navArgument("id") { type = NavType.StringType })) { e ->
                        val gid = e.arguments?.getString("id").orEmpty()
                        GameScreen(gid, onBack = { nav.popBackStack() }, onButtons = { nav.navigate("buttons/$gid") })
                    }
                    composable("drivers") { DriversScreen(onBack = { nav.popBackStack() }) }
                    composable("settings") { SettingsScreen(onBack = { nav.popBackStack() }, onButtons = { nav.navigate("buttons") }) }
                    composable("buttons") { ButtonMapperScreen(null, onBack = { nav.popBackStack() }) }
                    composable("buttons/{id}", arguments = listOf(navArgument("id") { type = NavType.StringType })) { e ->
                        ButtonMapperScreen(e.arguments?.getString("id"), onBack = { nav.popBackStack() })
                    }
                }
                UpdatePrompts()
            }
        }
    }
}
