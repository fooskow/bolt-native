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
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.boltnative.Bolt
import dev.boltnative.library.InstallState
import dev.boltnative.ui.ps2.BoltMark
import dev.boltnative.ui.ps2.GameTile
import dev.boltnative.ui.rememberLibraryVersion
import dev.boltnative.ui.theme.Ps2

@Composable
fun LibraryScreen(onOpenGame: (String) -> Unit, onDrivers: () -> Unit, onSettings: () -> Unit) {
    val version = rememberLibraryVersion()
    var tab by rememberSaveable { mutableStateOf("jak") }
    val catalog = Bolt.catalog
    val series = catalog.series
    val accent = Color(series.firstOrNull { it.id == tab }?.accent ?: 0xFF7FD3FFL)

    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 20.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            BoltMark(Modifier.size(34.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("BOLT NATIVE", style = MaterialTheme.typography.headlineSmall, color = Ps2.Ice)
                val ready = Bolt.library.all().count { it.state == InstallState.READY }
                Text("$ready pronti · ${catalog.games.size} giochi in catalogo", style = MaterialTheme.typography.labelSmall, color = Ps2.Dim)
            }
            IconButton(onClick = onDrivers) { Icon(Icons.Outlined.Memory, "Driver GPU", tint = Ps2.Crystal) }
            IconButton(onClick = onSettings) { Icon(Icons.Outlined.Settings, "Impostazioni", tint = Ps2.Crystal) }
        }
        Spacer(Modifier.height(12.dp))
        IsoFolderPanel()
        Spacer(Modifier.height(12.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(series, key = { it.id }) { s ->
                val selected = s.id == tab
                val c = Color(s.accent)
                Text(
                    s.title.uppercase(),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (selected) Ps2.Void else c,
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .background(if (selected) c else Color.Transparent)
                        .clickable { tab = s.id }
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        // `version` makes the grid re-read the library after imports and installs.
        val games = remember(tab, version) { catalog.gamesIn(tab) }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(170.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(bottom = 24.dp),
        ) {
            items(games, key = { it.id }) { g ->
                GameTile(g, Bolt.library.get(g.id), accent) { onOpenGame(g.id) }
            }
        }
    }
}
