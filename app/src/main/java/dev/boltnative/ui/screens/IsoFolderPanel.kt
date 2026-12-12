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
fun IsoFolderPanel() {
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
                    val added = withContext(Dispatchers.IO) { scanner.addAll(result.found) }
                    val portable = result.found.filter { it.game != null }
                    summary = buildString {
                        append("${portable.size} giochi portabili trovati")
                        if (added > 0) append(", $added aggiunti alla libreria")
                        if (portable.isNotEmpty()) append(": " + portable.joinToString { it.game!!.title })
                    }
                    unknown = result.found.filter { it.game == null }.map { "${it.file.name} (${it.serial})" }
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
        Column(Modifier.padding(14.dp)) {
            Text("CARTELLA DEI DISCHI PS2", style = MaterialTheme.typography.labelLarge, color = Ps2.Crystal)
            Spacer(Modifier.height(4.dp))
            Text(
                folder ?: "Scegli la cartella con le tue ISO (o CHD, CSO, BIN): Bolt riconosce da solo i giochi che può portare.",
                style = MaterialTheme.typography.bodyMedium, color = Ps2.Ice,
            )
            if (!hasAccess) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "Serve l'accesso a tutti i file: così i dischi restano dove sono, senza copie da 4-8 GB.",
                    style = MaterialTheme.typography.bodyMedium, color = Ps2.Warn,
                )
            }
            progress?.let { (i, n) ->
                Spacer(Modifier.height(8.dp))
                Text(
                    if (n == 0) "Cerco i dischi…" else "Riconosco i dischi: ${i}/${n}  $current",
                    style = MaterialTheme.typography.labelSmall, color = Ps2.Dim,
                )
                if (n == 0) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Ps2.Crystal)
                else LinearProgressIndicator(progress = { i.toFloat() / n }, modifier = Modifier.fillMaxWidth(), color = Ps2.Crystal)
            }
            summary?.let {
                Spacer(Modifier.height(8.dp))
                Text(it, style = MaterialTheme.typography.bodyMedium, color = Ps2.Ice)
            }
            if (unknown.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    "Senza port nativo per ora: " + unknown.joinToString(),
                    style = MaterialTheme.typography.labelSmall, color = Ps2.Dim,
                )
            }
            Spacer(Modifier.height(10.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!hasAccess && accessIntent != null) {
                    Ps2Button("Consenti accesso ai file", { ctx.startActivity(accessIntent) }, accent = Ps2.Warn)
                }
                Ps2Button(if (folder == null) "Scegli cartella" else "Cambia cartella", { picker.launch(null) })
                if (folder != null && hasAccess) {
                    Ps2Button("Scansiona di nuovo", { scan() }, accent = Ps2.Dim)
                }
            }
        }
    }
}
