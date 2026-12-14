package dev.boltnative.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import kotlinx.coroutines.launch
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.boltnative.Bolt
import dev.boltnative.catalog.Tier
import dev.boltnative.library.InstallState
import dev.boltnative.ui.ps2.BoltMark
import dev.boltnative.ui.ps2.GameTile
import dev.boltnative.ui.rememberLibraryVersion
import dev.boltnative.ui.theme.Ps2

@Composable
fun LibraryScreen(onOpenGame: (String) -> Unit, onDrivers: () -> Unit, onSettings: () -> Unit) {
    val version = rememberLibraryVersion()
    val catalog = Bolt.catalog
    // As in Peanuts Native: one grid with only the games found among the player's discs that Bolt
    // can port, in catalog order. Games without a native port yet never show up here.
    val games = remember(version) {
        catalog.games.filter { g ->
            val inst = Bolt.library.get(g.id)
            g.tier != Tier.SOON && inst != null && java.io.File(inst.discPath).exists()
        }
    }

    val unsupported = remember(version) { Bolt.settings.unsupportedFound }
    var shown by remember { mutableStateOf<Triple<String, String, String>?>(null) }

    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 20.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            BoltMark(Modifier.size(34.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("BOLT NATIVE", style = MaterialTheme.typography.headlineSmall, color = Ps2.Ice)
                val ready = games.count { Bolt.library.get(it.id)?.state == InstallState.READY }
                Text("${games.size} giochi da portare · $ready pronti", style = MaterialTheme.typography.labelSmall, color = Ps2.Dim)
            }
            val portingNow = games.any {
                val st = Bolt.library.get(it.id)?.state
                st == InstallState.SETTING_UP || st == InstallState.QUEUED
            } || HostedInstalls.running.isNotEmpty()
            if (portingNow) {
                val c = androidx.compose.ui.platform.LocalContext.current
                IconButton(onClick = { dev.boltnative.power.ScreensOffActivity.start(c) }) {
                    Icon(Icons.Outlined.PowerSettingsNew, "Spegni schermi (il porting continua)", tint = Ps2.Crystal)
                }
            }
            IconButton(onClick = onDrivers) { Icon(Icons.Outlined.Memory, "Driver GPU", tint = Ps2.Crystal) }
            IconButton(onClick = onSettings) { Icon(Icons.Outlined.Settings, "Impostazioni", tint = Ps2.Crystal) }
        }
        Spacer(Modifier.height(12.dp))
        IsoFolderPanel(hasGames = games.isNotEmpty())
        // A game left paused from its in-game menu ("Torna a Bolt"): one tap brings it back.
        val ctxPaused = androidx.compose.ui.platform.LocalContext.current
        val paused = remember(version) { dev.boltnative.ingame.PausedGame.current(ctxPaused) }
        paused?.let { pid ->
            Spacer(Modifier.height(10.dp))
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0x227FD3FF))
                    .clickable {
                        dev.boltnative.ingame.PausedGame.resumeIntent(ctxPaused)?.let { ctxPaused.startActivity(it) }
                    }
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("IN PAUSA", style = MaterialTheme.typography.labelSmall, color = Ps2.Crystal)
                    Text(catalog.game(pid)?.title ?: pid, style = MaterialTheme.typography.titleSmall, color = Ps2.Ice)
                }
                Text("RIPRENDI ▶", style = MaterialTheme.typography.labelLarge, color = Ps2.Crystal)
            }
        }
        Spacer(Modifier.height(14.dp))
        LazyVerticalGrid(
            columns = GridCells.Adaptive(170.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(bottom = 24.dp),
        ) {
            items(games, key = { it.id }) { g ->
                val accent = Color(catalog.series.firstOrNull { it.id == g.series }?.accent ?: 0xFF7FD3FFL)
                GameTile(g, Bolt.library.get(g.id), accent) { onOpenGame(g.id) }
            }
            // Discs found but not portable (e.g. a region the engine lacks): visible, with the reason.
            items(unsupported, key = { "x-" + it.first }) { u ->
                Box(
                    Modifier.fillMaxWidth().height(230.dp).clip(RoundedCornerShape(14.dp))
                        .background(Color(0x22FFFFFF)).clickable { shown = u }.padding(14.dp),
                ) {
                    Column {
                        Text(u.second, style = MaterialTheme.typography.titleSmall, color = Ps2.Dim)
                        Spacer(Modifier.height(6.dp))
                        Text("NON PORTABILE", style = MaterialTheme.typography.labelSmall, color = Ps2.Warn)
                        Spacer(Modifier.height(6.dp))
                        Text(u.third, style = MaterialTheme.typography.labelSmall, color = Ps2.Dim)
                    }
                }
            }
        }
    }
    shown?.let { u ->
        val ctx = androidx.compose.ui.platform.LocalContext.current
        val scope = androidx.compose.runtime.rememberCoroutineScope()
        val path = Bolt.settings.unsupportedPath(u.first)
        var exporting by remember { mutableStateOf<String?>(null) }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { shown = null },
            confirmButton = { androidx.compose.material3.TextButton(onClick = { shown = null }) { Text("OK") } },
            dismissButton = if (path == null) null else (@Composable {
                // What a port of this release needs from the user's own disc: its executable and layout.
                androidx.compose.material3.TextButton(enabled = exporting == null || exporting!!.startsWith("Errore"), onClick = {
                    exporting = "Estrazione…"
                    scope.launch {
                        exporting = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            runCatching { dev.boltnative.diag.DiscProbe.export(ctx, java.io.File(path), u.second) }
                                .fold({ "Fatto: Download/Bolt Native/${it.zipName}" }, { "Errore: ${it.message}" })
                        }
                    }
                }) { Text("Esporta file per il supporto") }
            }),
            title = { Text(u.second) },
            text = { Text("${u.third}\n\nDisco: ${u.first}" + (exporting?.let { "\n\n$it" } ?: "")) },
        )
    }
}
