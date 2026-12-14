package dev.boltnative.game

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import dev.boltnative.Bolt
import dev.boltnative.R
import dev.boltnative.catalog.Game
import dev.boltnative.covers.Covers
import dev.boltnative.library.InstallState
import dev.boltnative.ui.MainActivity
import java.io.File

/**
 * Starts one game directly, without Bolt's menus, as Peanuts Native's shortcuts do: from a pinned
 * home-screen shortcut, or from a frontend (Cocoon, ES-DE, Daijishō...) through
 *   boltnative://play/<game id>        (a VIEW intent)
 * or the explicit activity with the extra "game". A game that is not ready opens its page in Bolt.
 */
class ShortcutActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Bolt.init(applicationContext)
        val id = intent.getStringExtra(EXTRA_GAME) ?: intent.data?.takeIf { it.scheme == SCHEME }?.lastPathSegment
        val game = id?.let { Bolt.catalog.game(it) }
        if (game == null) {
            Toast.makeText(this, "Gioco sconosciuto: $id", Toast.LENGTH_LONG).show()
            finish()
            return
        }
        val delay = intent.getLongExtra(EXTRA_DELAY_MS, 0L)
        if (delay > 0) {
            // "Riavvia gioco" from the in-game menu: the old game process is ending; start again after it.
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ launch(game); finish() }, delay)
            return
        }
        launch(game)
        finish()
    }

    private fun launch(game: Game) {
        val inst = Bolt.library.get(game.id)
        val planner = LaunchPlanner(this)
        val engine = Bolt.engines[game.engine]
        if (inst == null || inst.state != InstallState.READY || engine == null) {
            openPage(game, "${game.title} non è ancora pronto: completa l'installazione in Bolt.")
            return
        }
        val plan = if (engine.hosted != null) {
            if (planner.hostedInstalled(game, engine)) planner.hostedPlay(game, inst)
            else LaunchPlanner.Plan.NotReady("${game.title} non è ancora installato con SafeHouse.")
        } else {
            planner.plan(game, inst)
        }
        when (plan) {
            is LaunchPlanner.Plan.Native -> startActivity(plan.intent)
            is LaunchPlanner.Plan.Hosted -> startActivity(plan.intent)
            is LaunchPlanner.Plan.External -> startActivity(plan.intent)
            is LaunchPlanner.Plan.NotReady -> openPage(game, plan.reason)
        }
    }

    private fun openPage(game: Game, why: String) {
        Toast.makeText(this, why, Toast.LENGTH_LONG).show()
        startActivity(
            Intent(this, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_OPEN_GAME, game.id)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        )
    }

    companion object {
        const val EXTRA_GAME = "game"
        const val EXTRA_DELAY_MS = "delay_ms"
        const val SCHEME = "boltnative"

        fun uriFor(game: Game): Uri = Uri.parse("$SCHEME://play/${game.id}")

        /** The command a frontend can run: `am start` with the game's link. */
        fun amCommand(context: Context, game: Game): String =
            "am start -a android.intent.action.VIEW -d ${uriFor(game)} ${context.packageName}"

        fun launchIntent(context: Context, game: Game): Intent =
            Intent(Intent.ACTION_VIEW, uriFor(game)).setClassName(context, ShortcutActivity::class.java.name)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        /** Asks the home screen / frontend to pin a shortcut with the game's cover. */
        fun pin(context: Context, game: Game): Boolean {
            if (!ShortcutManagerCompat.isRequestPinShortcutSupported(context)) return false
            val icon = coverIcon(context, game) ?: IconCompat.createWithResource(context, R.drawable.ic_bolt_launcher)
            val info = ShortcutInfoCompat.Builder(context, "game-${game.id}")
                .setShortLabel(game.title.take(24))
                .setLongLabel(game.title)
                .setIcon(icon)
                .setIntent(launchIntent(context, game))
                .build()
            return ShortcutManagerCompat.requestPinShortcut(context, info, null)
        }

        /** The downloaded cover, cropped to a square (home screens mask icons to a square or circle). */
        private fun coverIcon(context: Context, game: Game): IconCompat? {
            val serial = Covers.serialFor(game) ?: return null
            val file = File(context.filesDir, "covers/$serial.jpg")
            if (!file.exists()) return null
            val bmp = BitmapFactory.decodeFile(file.path) ?: return null
            val side = minOf(bmp.width, bmp.height)
            val square = Bitmap.createBitmap(bmp, (bmp.width - side) / 2, 0, side, side)
            return IconCompat.createWithBitmap(Bitmap.createScaledBitmap(square, 256, 256, true))
        }
    }
}
