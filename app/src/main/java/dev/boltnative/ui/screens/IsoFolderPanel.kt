package dev.boltnative.ui.screens

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import dev.boltnative.Bolt
import dev.boltnative.library.FolderScanner
import dev.boltnative.ui.ps2.GlassPanel
import dev.boltnative.ui.ps2.Ps2Button
import dev.boltnative.ui.theme.Ps2
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Scan state shared across recompositions and screens for this app session. */
private object FolderScanState {
    var scannedThisSession = false
    var summary: String? = null
    var unknown: List<String> = emptyList()
}

/**
 * The PS2 disc folder: pick it once, Bolt scans it (at every start, and on demand), recognises
 * each disc by its serial and adds every game it can port to the library, reading the disc in place.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun IsoFolderPanel(hasGames: Boolean) {
    val ctx = LocalContext.current
    val scanner = remember { FolderScanner(ctx) }
    val scope = rememberCoroutineScope()
    var folder by remember { mutableStateOf(Bolt.settings.isoFolder) }
    var hasAccess by remember { mutableStateOf(scanner.hasAccess()) }
    var progress by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var current by remember { mutableStateOf("") }
    var summary by remember { mutableStateOf(FolderScanState.summary) }
    var unknown by remember { mutableStateOf(FolderScanState.unknown) }

    LifecycleResumeEffect(Unit) {
        hasAccess = scanner.hasAccess()
        onPauseOrDispose { }
    }

    fun scan() {
        val dir = folder?.let { File(it) } ?: return
        if (progress != null) return
        progress = 0 to 0
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                scanner.scan(dir) { i, n, name -> progress = i to n; current = name }
            }
            when (result) {
                is FolderScanner.Result.Ok -> {
                    withContext(Dispatchers.IO) { scanner.addAll(result.found) }
                    val portable = result.found.count { it.game != null && it.game.tier != dev.boltnative.catalog.Tier.SOON }
                    // Discs Bolt recognizes but cannot port (e.g. a region the engine lacks): say why.
                    // Discs Bolt recognizes but cannot port: shown in the grid with the reason.
                    result.found.filter { it.game == null }.forEach { f ->
                        dev.boltnative.Bolt.catalog.unsupportedReason(f.serial)?.let { dev.boltnative.Bolt.settings.setUnsupportedPath(it.serial, f.file.path) }
                    }
                    dev.boltnative.Bolt.settings.unsupportedFound = result.found.filter { it.game == null }
                        .mapNotNull { dev.boltnative.Bolt.catalog.unsupportedReason(it.serial) }
                        .distinct()
                        .map { Triple(it.serial, it.title, it.reason) }
                    summary = if (portable == 0) "Nessun gioco portabile in questa cartella" else null
                    unknown = emptyList()
                }
                is FolderScanner.Result.NeedsAccess -> summary = result.reason
                is FolderScanner.Result.Failed -> summary = result.reason
            }
            FolderScanState.summary = summary
            FolderScanState.unknown = unknown
            FolderScanState.scannedThisSession = true
            progress = null
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val path = scanner.pathOf(uri)
        if (path == null) {
            summary = "Non riesco a leggere questa cartella: scegline una nella memoria del Thor o sulla microSD."
        } else {
            Bolt.settings.isoFolder = path.path
            folder = path.path
            scan()
        }
    }
    val accessIntent = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${ctx.packageName}"))
        } else null
    }

    // Scan once per app session as soon as the folder is readable.
    LaunchedEffect(folder, hasAccess) {
        if (folder != null && hasAccess && !FolderScanState.scannedThisSession) scan()
    }

    GlassPanel(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            androidx.compose.foundation.layout.Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("CARTELLA DEI DISCHI", style = MaterialTheme.typography.labelSmall, color = Ps2.Crystal)
                    Text(
                        folder ?: "Scegli la cartella con i tuoi dump PS2: compaiono qui sotto i giochi che Bolt può portare.",
                        style = MaterialTheme.typography.bodyMedium, color = Ps2.Ice, maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                }
                if (!hasAccess && accessIntent != null) {
                    Ps2Button("Consenti accesso", { ctx.startActivity(accessIntent) }, accent = Ps2.Warn)
                    Spacer(Modifier.padding(4.dp))
                }
                Ps2Button(if (folder == null) "Scegli" else "Cambia", { picker.launch(null) })
                if (folder != null && hasAccess) {
                    Spacer(Modifier.padding(4.dp))
                    Ps2Button("Aggiorna", { scan() }, accent = Ps2.Dim)
                }
            }
            progress?.let { (i, n) ->
                Spacer(Modifier.height(6.dp))
                if (n == 0) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Ps2.Crystal)
                else LinearProgressIndicator(progress = { i.toFloat() / n }, modifier = Modifier.fillMaxWidth(), color = Ps2.Crystal)
            }
            if (!hasAccess) {
                Text("Serve l'accesso a tutti i file: i dischi restano dove sono, senza copie.",
                    style = MaterialTheme.typography.labelSmall, color = Ps2.Warn)
            } else if (progress == null && !hasGames) {
                summary?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = Ps2.Dim) }
            }
        }
    }
}
