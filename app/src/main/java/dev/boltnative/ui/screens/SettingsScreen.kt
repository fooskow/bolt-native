package dev.boltnative.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.boltnative.Bolt
import dev.boltnative.BuildConfig
import dev.boltnative.ui.ps2.GlassPanel
import dev.boltnative.ui.ps2.Ps2Button
import dev.boltnative.ui.UpdateDialog
import dev.boltnative.update.UpdateInfo
import dev.boltnative.update.Updater
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import dev.boltnative.ui.theme.Ps2

@Composable
fun SettingsScreen(onBack: () -> Unit, onButtons: () -> Unit = {}) {
    val s = Bolt.settings
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 20.dp).verticalScroll(rememberScrollState())) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Indietro", tint = Ps2.Crystal) }
            Text("IMPOSTAZIONI", style = MaterialTheme.typography.titleLarge, color = Ps2.Ice)
        }
        Spacer(Modifier.height(12.dp))
        GlassPanel(Modifier.fillMaxWidth()) {
            Column {
                Toggle("Installazioni pesanti solo in carica", "Compilazione GOAL e probe di luce partono solo con il Thor collegato: niente calore né batteria consumata.",
                    s.buildOnlyWhileCharging) { s.buildOnlyWhileCharging = it }
                Toggle("Companion sul secondo schermo", "Collezionabili e stato termico sullo schermo inferiore del Thor.", s.showCompanion) { s.showCompanion = it }
                Toggle("Animazione di avvio", "Le torri di cristallo all'apertura dell'app.", s.bootAnimation) { s.bootAnimation = it }
                Toggle("Atmosfera sonora nei menu", "Un bordone ambient generato in tempo reale, in stile menu PS2.", s.menuAmbience) { s.menuAmbience = it }
                var limit by remember { mutableFloatStateOf(s.tempLimitC.toFloat()) }
                Spacer(Modifier.height(10.dp))
                Text("Soglia di comfort termico: ${limit.toInt()}°C", style = MaterialTheme.typography.titleMedium, color = Ps2.Ice)
                Text("Oltre questa temperatura il governor abbassa risoluzione e frame rate prima che il sistema faccia throttling.",
                    style = MaterialTheme.typography.bodyMedium, color = Ps2.Dim)
                Slider(value = limit, onValueChange = { limit = it }, onValueChangeFinished = { s.tempLimitC = limit.toInt() }, valueRange = 45f..70f, steps = 24)
            }
        }
        Spacer(Modifier.height(16.dp))
        GlassPanel(Modifier.fillMaxWidth()) {
            Column {
                Text("Controlli", style = MaterialTheme.typography.titleMedium, color = Ps2.Ice)
                Text("Quale tasto della Thor fa ✕ ○ □ △, L1/R1/L2/R2, Start e Select in tutti i giochi. Ogni gioco può avere anche la sua.",
                    style = MaterialTheme.typography.bodyMedium, color = Ps2.Dim)
                Spacer(Modifier.height(8.dp))
                Ps2Button("Mappa tasti PS2", onButtons)
            }
        }
        Spacer(Modifier.height(16.dp))
        UpdatesPanel()
        Spacer(Modifier.height(16.dp))
        Text("Bolt Native ${BuildConfig.VERSION_NAME} · GPL-3.0-or-later · nessun dato di gioco incluso: i giochi arrivano dai tuoi dischi.",
            style = MaterialTheme.typography.labelSmall, color = Ps2.Faint)
        Spacer(Modifier.height(32.dp))
    }
}

@Composable
private fun Toggle(title: String, body: String, initial: Boolean, onChange: (Boolean) -> Unit) {
    var v by remember { mutableStateOf(initial) }
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = Ps2.Ice)
            Text(body, style = MaterialTheme.typography.bodyMedium, color = Ps2.Dim)
        }
        Switch(checked = v, onCheckedChange = { v = it; onChange(it) })
    }
}

/** Settings → Aggiornamenti: version, start-up check toggle, "Cerca aggiornamenti" (forced). */
@Composable
private fun UpdatesPanel() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val updater = remember { Updater(ctx.applicationContext) }
    var status by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf(false) }
    var available by remember { mutableStateOf<UpdateInfo?>(null) }
    GlassPanel(Modifier.fillMaxWidth()) {
        Column {
            Text("AGGIORNAMENTI", style = MaterialTheme.typography.labelLarge, color = Ps2.Crystal)
            Spacer(Modifier.height(4.dp))
            Text("Versione installata ${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE}) · da github.com/${updater.repo}",
                style = MaterialTheme.typography.bodyMedium, color = Ps2.Dim)
            Toggle("Cerca aggiornamenti all'avvio", "All'apertura di Bolt, al massimo ogni 6 ore. Ti mostra il changelog prima di scaricare.",
                updater.checkAtStart) { updater.checkAtStart = it }
            Spacer(Modifier.height(8.dp))
            Ps2Button(if (checking) "Ricerca…" else "Cerca aggiornamenti", {
                checking = true
                status = null
                scope.launch {
                    val r = withContext(Dispatchers.IO) { updater.check(force = true) }
                    checking = false
                    when (r) {
                        is Updater.Check.Available -> available = r.info
                        Updater.Check.UpToDate -> status = "Hai già l'ultima versione."
                        is Updater.Check.Failed -> status = r.reason
                    }
                }
            }, enabled = !checking)
            status?.let { Spacer(Modifier.height(6.dp)); Text(it, style = MaterialTheme.typography.bodyMedium, color = Ps2.Crystal) }
        }
    }
    available?.let { UpdateDialog(it, updater) { available = null } }
}
