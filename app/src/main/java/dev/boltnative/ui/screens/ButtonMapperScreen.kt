package dev.boltnative.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.boltnative.Bolt
import dev.boltnative.input.ButtonMap
import dev.boltnative.input.Ps2Button
import dev.boltnative.ui.ps2.GlassPanel
import dev.boltnative.ui.ps2.Ps2Button as Ps2Btn
import dev.boltnative.ui.theme.Ps2
import kotlinx.coroutines.delay

/** A key code's name for the screen: "BUTTON_A" -> "A". */
private fun keyName(code: Int): String {
    val n = android.view.KeyEvent.keyCodeToString(code).removePrefix("KEYCODE_")
    return when {
        n.startsWith("BUTTON_THUMB") -> if (n.endsWith("L")) "Stick sinistro (premuto)" else "Stick destro (premuto)"
        n.startsWith("BUTTON_") -> n.removePrefix("BUTTON_")
        n.startsWith("DPAD_") -> "Croce " + n.removePrefix("DPAD_").lowercase()
        else -> n
    }
}

/** The PlayStation face-button colors. */
private fun symbolColor(b: Ps2Button) = when (b) {
    Ps2Button.CROSS -> Color(0xFF7CB2E8)
    Ps2Button.CIRCLE -> Color(0xFFFF6B6B)
    Ps2Button.SQUARE -> Color(0xFFE88AC8)
    Ps2Button.TRIANGLE -> Color(0xFF4FD1A5)
    else -> Ps2.Ice
}

/**
 * The PS2 button mapper: every PS2 button and the Thor button that plays it. Tap a PS2 button,
 * press the Thor button you want. Global for every game, or a game's own map (gameId).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ButtonMapperScreen(gameId: String?, onBack: () -> Unit) {
    val game = gameId?.let { Bolt.catalog.game(it) }
    var custom by remember { mutableStateOf(gameId != null && Bolt.settings.gameButtons(gameId) != null) }
    var map by remember {
        mutableStateOf(if (gameId != null) Bolt.settings.buttonsFor(gameId) else Bolt.settings.globalButtons)
    }
    var capturing by remember { mutableStateOf<Ps2Button?>(null) }
    val editable = gameId == null || custom

    val ctx = androidx.compose.ui.platform.LocalContext.current
    fun save(m: ButtonMap) {
        map = m
        if (gameId == null) Bolt.settings.globalButtons = m else if (custom) Bolt.settings.setGameButtons(gameId, m)
        // The game running now (paused behind Bolt) picks the change up at its next key press.
        val active = dev.boltnative.ingame.InGameMenu.activeGame(ctx)
        if (active != null && (gameId == null || gameId == active)) {
            dev.boltnative.input.ButtonRemap.writeActive(ctx, Bolt.settings.buttonsFor(active))
        }
    }

    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 20.dp).verticalScroll(rememberScrollState())) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Indietro", tint = Ps2.Crystal) }
            Column {
                Text("MAPPA TASTI PS2", style = MaterialTheme.typography.headlineSmall, color = Ps2.Ice)
                Text(game?.title ?: "Tutti i giochi", style = MaterialTheme.typography.labelSmall, color = Ps2.Dim)
            }
        }
        Spacer(Modifier.height(10.dp))
        GlassPanel(Modifier.fillMaxWidth()) {
            Column {
                Text(
                    "Tocca un tasto PS2 e premi sulla Thor il tasto che vuoi usare. Vale in tutti i motori di Bolt, Sly compreso, " +
                        "dal prossimo avvio del gioco. Gli stick analogici restano quelli della Thor.",
                    style = MaterialTheme.typography.labelSmall, color = Ps2.Dim,
                )
                if (gameId != null) {
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Mappatura solo per questo gioco", style = MaterialTheme.typography.bodyMedium, color = Ps2.Ice)
                            Text(if (custom) "Questo gioco ha la sua mappatura" else "Usa la mappatura di tutti i giochi",
                                style = MaterialTheme.typography.labelSmall, color = Ps2.Dim)
                        }
                        Switch(checked = custom, onCheckedChange = { on ->
                            custom = on
                            if (on) Bolt.settings.setGameButtons(gameId, map)
                            else { Bolt.settings.setGameButtons(gameId, null); map = Bolt.settings.globalButtons }
                            if (dev.boltnative.ingame.InGameMenu.activeGame(ctx) == gameId) {
                                dev.boltnative.input.ButtonRemap.writeActive(ctx, Bolt.settings.buttonsFor(gameId))
                            }
                        })
                    }
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Ps2Button.values().forEach { b ->
                val changed = map.keyFor(b) != b.engineCode
                Row(
                    Modifier.width(250.dp).border(1.dp, if (changed) Ps2.Crystal else Color(0x33FFFFFF), RoundedCornerShape(12.dp))
                        .background(Color(0x18FFFFFF), RoundedCornerShape(12.dp))
                        .clickable(enabled = editable) { capturing = b }
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(42.dp).border(2.dp, symbolColor(b), CircleShape), contentAlignment = Alignment.Center) {
                        Text(b.symbol, color = symbolColor(b), fontSize = if (b.symbol.length > 2) 10.sp else 18.sp, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(b.label, style = MaterialTheme.typography.bodyMedium, color = Ps2.Ice)
                        Text("Thor: ${keyName(map.keyFor(b))}", style = MaterialTheme.typography.labelSmall,
                            color = if (changed) Ps2.Crystal else Ps2.Dim)
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Ps2Btn("Ripristina predefiniti", { save(ButtonMap.DEFAULT) }, enabled = editable, accent = Ps2.Dim)
            Ps2Btn("Stile Nintendo (✕/○ e □/△ scambiati)", {
                save(ButtonMap.DEFAULT
                    .with(Ps2Button.CROSS, Ps2Button.CIRCLE.engineCode).with(Ps2Button.CIRCLE, Ps2Button.CROSS.engineCode)
                    .with(Ps2Button.SQUARE, Ps2Button.TRIANGLE.engineCode).with(Ps2Button.TRIANGLE, Ps2Button.SQUARE.engineCode))
            }, enabled = editable, accent = Ps2.Dim)
        }
        Spacer(Modifier.height(32.dp))
    }

    capturing?.let { b ->
        val focus = remember { FocusRequester() }
        var seconds by remember { mutableStateOf(10) }
        LaunchedEffect(b) {
            runCatching { focus.requestFocus() }
            while (seconds > 0) { delay(1000); seconds-- }
            capturing = null
        }
        AlertDialog(
            onDismissRequest = { capturing = null },
            confirmButton = { TextButton(onClick = { capturing = null }) { Text("Annulla") } },
            title = { Text("${b.symbol}  ${b.label}") },
            text = {
                Box(
                    Modifier.fillMaxWidth().height(90.dp).focusRequester(focus).focusable()
                        .onPreviewKeyEvent { e ->
                            val code = e.nativeKeyEvent.keyCode
                            if (code == android.view.KeyEvent.KEYCODE_VOLUME_UP || code == android.view.KeyEvent.KEYCODE_VOLUME_DOWN ||
                                code == android.view.KeyEvent.KEYCODE_POWER
                            ) return@onPreviewKeyEvent false
                            if (e.type == KeyEventType.KeyUp) {
                                save(map.with(b, code))
                                capturing = null
                            }
                            true
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text("Premi sulla Thor il tasto per ${b.label}… ($seconds)", color = Ps2.Ice)
                }
            },
        )
    }
}
