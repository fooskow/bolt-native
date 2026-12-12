package dev.boltnative.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.boltnative.BuildConfig
import dev.boltnative.ui.ps2.BoltMark
import dev.boltnative.ui.ps2.Ps2Button
import dev.boltnative.ui.theme.Ps2
import dev.boltnative.update.UpdateInfo
import dev.boltnative.update.Updater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Release notes as headings, bullets and paragraphs, in Bolt's style. */
@Composable
fun Changelog(markdown: String, modifier: Modifier = Modifier) {
    Column(modifier.verticalScroll(rememberScrollState())) {
        UpdateInfo.changelogBlocks(markdown).forEach { b ->
            when (b) {
                is UpdateInfo.Block.Heading -> {
                    Spacer(Modifier.height(8.dp))
                    Text(b.text.uppercase(), style = MaterialTheme.typography.labelLarge, color = Ps2.Crystal)
                    Spacer(Modifier.height(4.dp))
                }
                is UpdateInfo.Block.Bullet -> Row(Modifier.padding(vertical = 2.dp)) {
                    Text("•", color = Ps2.Crystal)
                    Spacer(Modifier.width(8.dp))
                    Text(b.text, style = MaterialTheme.typography.bodyMedium, color = Ps2.Ice)
                }
                is UpdateInfo.Block.Text -> Text(b.text, style = MaterialTheme.typography.bodyMedium, color = Ps2.Dim,
                    modifier = Modifier.padding(vertical = 2.dp))
            }
        }
    }
}

/**
 * "Aggiornamento disponibile": version, changelog, then download with progress and the system
 * installer. "Più tardi" asks again at the next check; "Salta" skips this version until a newer one.
 */
@Composable
fun UpdateDialog(info: UpdateInfo, updater: Updater, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var progress by remember { mutableStateOf<Float?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var cancel by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = { if (progress == null) onDismiss() },
        containerColor = Ps2.Deep,
        shape = RoundedCornerShape(14.dp),
        icon = { BoltMark(Modifier.height(40.dp).width(40.dp)) },
        title = {
            Column {
                Text("AGGIORNAMENTO DISPONIBILE", style = MaterialTheme.typography.titleMedium, color = Ps2.Ice)
                Text("${BuildConfig.VERSION_NAME}  →  ${info.versionName}" +
                    if (info.apkSize > 0) "   ·   ${info.apkSize / (1024 * 1024)} MB" else "",
                    style = MaterialTheme.typography.labelSmall, color = Ps2.Dim)
            }
        },
        text = {
            Column {
                Changelog(info.changelog, Modifier.fillMaxWidth().heightIn(max = 320.dp))
                progress?.let {
                    Spacer(Modifier.height(12.dp))
                    LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth(), color = Ps2.Crystal)
                    Text("Download ${(it * 100).toInt()}%", style = MaterialTheme.typography.labelSmall, color = Ps2.Dim)
                }
                error?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = Ps2.Bad)
                }
            }
        },
        confirmButton = {
            if (progress == null) {
                Ps2Button("Aggiorna", {
                    if (!updater.canInstall()) {
                        error = "Consenti a Bolt Native di installare app, poi premi di nuovo Aggiorna."
                        ctx.startActivity(updater.unknownSourcesIntent())
                        return@Ps2Button
                    }
                    error = null
                    cancel = false
                    progress = 0f
                    scope.launch {
                        val result = withContext(Dispatchers.IO) {
                            runCatching {
                                val apk = updater.download(info) { done, total ->
                                    if (total > 0) progress = done.toFloat() / total
                                    !cancel
                                }
                                updater.install(apk)
                            }
                        }
                        result.onFailure { e ->
                            progress = null
                            error = e.message ?: "Aggiornamento non riuscito"
                        }
                    }
                })
            } else {
                TextButton(onClick = { cancel = true; progress = null }) { Text("Annulla", color = Ps2.Warn) }
            }
        },
        dismissButton = {
            if (progress == null) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { updater.skippedCode = info.versionCode; onDismiss() }) {
                        Text("Salta versione", color = Ps2.Faint)
                    }
                    TextButton(onClick = onDismiss) { Text("Più tardi", color = Ps2.Dim) }
                }
            }
        },
    )
}

/** Shown once after an update: what changed in the version now running. */
@Composable
fun WhatsNewDialog(versionName: String, notes: String, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Ps2.Deep,
        shape = RoundedCornerShape(14.dp),
        icon = { BoltMark(Modifier.height(40.dp).width(40.dp)) },
        title = { Text("NOVITÀ DI $versionName", style = MaterialTheme.typography.titleMedium, color = Ps2.Ice) },
        text = { Changelog(notes, Modifier.fillMaxWidth().heightIn(max = 360.dp)) },
        confirmButton = { Ps2Button("Ok", onDismiss) },
    )
}
