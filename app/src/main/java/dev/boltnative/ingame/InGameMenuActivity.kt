package dev.boltnative.ingame

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.BatteryManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import dev.boltnative.Bolt
import dev.boltnative.game.ShortcutActivity
import dev.boltnative.ui.MainActivity
import dev.boltnative.ui.theme.BoltTheme
import dev.boltnative.ui.theme.Ps2
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The in-game menu (Back on the Thor), over a paused game: resume, screenshot, button map, back to
 * Bolt with the game paused, restart, quit. Runs in the game's process and task (see the two
 * subclasses), translucent, so the game activity below is paused, not stopped or killed.
 */
open class InGameMenuActivity : ComponentActivity() {

    private val gameId by lazy { intent.getStringExtra(EXTRA_GAME) ?: InGameMenu.activeGame(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        val title = gameId?.let { Bolt.catalog.game(it)?.title } ?: "Gioco"
        val shot = InGameMenu.snapshot
        setContent { BoltTheme { Menu(title, shot) } }
    }

    override fun finish() {
        super.finish()
        overridePendingTransition(0, android.R.anim.fade_out)
    }

    @Composable
    private fun Menu(title: String, shot: Bitmap?) {
        var confirm by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }
        val first = remember { FocusRequester() }
        LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
        Box(Modifier.fillMaxSize().background(Color(0xD902041A))) {
            Row(Modifier.fillMaxSize().padding(horizontal = 48.dp, vertical = 32.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1.1f)) {
                    Text("IN PAUSA", style = MaterialTheme.typography.labelLarge, color = Ps2.Crystal)
                    Text(title, style = MaterialTheme.typography.headlineSmall, color = Ps2.Ice)
                    Spacer(Modifier.height(14.dp))
                    Box(
                        Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(14.dp))
                            .border(1.dp, Color(0x557FD3FF), RoundedCornerShape(14.dp)).background(Color.Black),
                    ) {
                        shot?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(statusLine(), style = MaterialTheme.typography.labelSmall, color = Ps2.Dim)
                }
                Spacer(Modifier.width(40.dp))
                Column(Modifier.weight(0.9f).fillMaxHeight(), verticalArrangement = Arrangement.Center) {
                    Item("Riprendi", "Torna al gioco", Modifier.focusRequester(first)) { finish() }
                    Item("Salva screenshot", if (shot != null) "In Immagini › Bolt Native" else "Anteprima non disponibile", enabled = shot != null) {
                        shot?.let { saveScreenshot(it, title) }
                    }
                    Item("Mappa tasti", "Le modifiche valgono subito; Indietro per tornare al gioco") { openInBolt(buttons = true) }
                    Item("Torna a Bolt", "Il gioco resta in pausa: lo riprendi dalla libreria") { openInBolt(buttons = false) }
                    Item("Riavvia gioco", "Riparte da capo") {
                        confirm = "Riavviare il gioco? I progressi non salvati andranno persi." to { restart() }
                    }
                    Item("Esci dal gioco", "Chiude il gioco e torna alla sua pagina", accent = Ps2.Warn) {
                        confirm = "Uscire dal gioco? I progressi non salvati andranno persi." to { quit() }
                    }
                }
            }
        }
        confirm?.let { (text, action) ->
            AlertDialog(
                onDismissRequest = { confirm = null },
                confirmButton = { TextButton(onClick = { confirm = null; action() }) { Text("Sì") } },
                dismissButton = { TextButton(onClick = { confirm = null }) { Text("Annulla") } },
                text = { Text(text) },
            )
        }
    }

    @Composable
    private fun Item(label: String, hint: String, modifier: Modifier = Modifier, enabled: Boolean = true, accent: Color = Ps2.Crystal, onClick: () -> Unit) {
        val source = remember { MutableInteractionSource() }
        val focused by source.collectIsFocusedAsState()
        Column(
            modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(10.dp))
                .background(if (focused) accent.copy(alpha = 0.18f) else Color(0x14FFFFFF))
                .border(1.dp, if (focused) accent else Color.Transparent, RoundedCornerShape(10.dp))
                .clickable(interactionSource = source, indication = null, enabled = enabled, onClick = onClick)
                .padding(horizontal = 18.dp, vertical = 10.dp),
        ) {
            Text(label.uppercase(), style = MaterialTheme.typography.titleSmall, color = if (enabled) (if (focused) accent else Ps2.Ice) else Ps2.Dim)
            Text(hint, style = MaterialTheme.typography.labelSmall, color = Ps2.Dim)
        }
    }

    private fun statusLine(): String {
        val clock = SimpleDateFormat("HH:mm", Locale.ITALY).format(Date())
        val bm = getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val pct = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        val charging = bm.isCharging
        return "$clock · batteria $pct%" + if (charging) " (in carica)" else ""
    }

    private fun saveScreenshot(bmp: Bitmap, title: String) {
        val name = title.replace(Regex("[^A-Za-z0-9]+"), "-").trim('-') + "-" +
            SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date()) + ".png"
        val ok = runCatching {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, name)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Bolt Native")
            }
            val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)!!
            contentResolver.openOutputStream(uri)!!.use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }.isSuccess
        Toast.makeText(this, if (ok) "Screenshot salvato: $name" else "Screenshot non salvato", Toast.LENGTH_SHORT).show()
    }

    /** Bolt in front, the game paused behind it (its process and activity stay as they are). */
    private fun openInBolt(buttons: Boolean) {
        gameId?.let { PausedGame.mark(this, it, javaClass.name) }
        val i = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        if (buttons && gameId != null) i.putExtra(MainActivity.EXTRA_OPEN_BUTTONS, gameId)
        startActivity(i)
        finish()
    }

    private fun restart() {
        val id = gameId ?: return quit()
        PausedGame.clear(this)
        startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse("${ShortcutActivity.SCHEME}://play/$id"), this, ShortcutActivity::class.java)
                .putExtra(ShortcutActivity.EXTRA_DELAY_MS, 900L)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        endProcess()
    }

    private fun quit() {
        PausedGame.clear(this)
        val i = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        gameId?.let { i.putExtra(MainActivity.EXTRA_OPEN_GAME, it) }
        startActivity(i)
        endProcess()
    }

    /** The game's process ends (its engine keeps state no other way can reset); Bolt's own process stays. */
    private fun endProcess() {
        Handler(Looper.getMainLooper()).postDelayed({ Process.killProcess(Process.myPid()) }, 150)
    }

    companion object {
        const val EXTRA_GAME = "dev.boltnative.MENU_GAME"
    }
}

/** The menu in Bolt's game process (":game", EngineActivity). */
class GameMenuActivity : InGameMenuActivity()

/** The menu in SafeHouse's game process (":sh_game", Sly). */
class SafeHouseMenuActivity : InGameMenuActivity()
