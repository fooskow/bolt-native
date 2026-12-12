package dev.boltnative.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.boltnative.Bolt
import dev.boltnative.drivers.DriverManager
import dev.boltnative.drivers.DriverProbeService
import dev.boltnative.ui.ps2.GlassPanel
import dev.boltnative.ui.ps2.Ps2Button
import dev.boltnative.ui.theme.Ps2
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Driver packages: import (AdrenoTools .zip or a bare Turnip .so), test each one in a throw-away
 * process, pick the default, delete. Per-game overrides are on each game's page.
 */
@Composable
fun DriversScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var refresh by remember { mutableIntStateOf(0) }
    var message by remember { mutableStateOf<String?>(null) }
    val probes = remember { mutableStateMapOf<String, String>() }
    val drivers = remember(refresh) { Bolt.drivers.list() }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            message = withContext(Dispatchers.IO) {
                runCatching { "Installato: ${Bolt.drivers.import(uri).meta.name}" }.getOrElse { it.message ?: "Importazione fallita" }
            }
            refresh++
        }
    }

    fun probe(id: String, pkg: DriverManager.Installed?) {
        probes[id] = "Test in corso…"
        scope.launch {
            val json = DriverProbeService.probe(ctx, pkg)
            probes[id] = if (json == null) {
                "✗ Il driver ha fatto chiudere il test: non usarlo"
            } else {
                val o = JSONObject(json)
                if (o.optBoolean("instance")) "✓ ${o.optString("device")} · Vulkan ${o.optString("apiVersion")} · driver ${o.optString("driverVersion")}"
                else "✗ ${o.optString("detail")}"
            }
        }
    }

    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 20.dp).verticalScroll(rememberScrollState())) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Indietro", tint = Ps2.Crystal) }
            Text("DRIVER GPU", style = MaterialTheme.typography.titleLarge, color = Ps2.Ice)
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "I driver esterni (Turnip) agiscono sui motori Vulkan, come OpenRAC con grafica Enhanced. " +
                "Ogni driver viene provato in un processo separato: se crasha, il gioco non ne risente. " +
                "Se un avvio crasha con un driver nuovo, al successivo Bolt torna da solo all'ultimo che funzionava.",
            style = MaterialTheme.typography.bodyMedium, color = Ps2.Dim,
        )
        Spacer(Modifier.height(14.dp))
        Ps2Button("Importa driver (.zip o .so)", { picker.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) })
        message?.let { Spacer(Modifier.height(8.dp)); Text(it, color = Ps2.Crystal, style = MaterialTheme.typography.bodyMedium) }
        Spacer(Modifier.height(16.dp))

        DriverCard(
            title = "Driver di sistema (Qualcomm)", subtitle = "Sempre disponibile",
            isDefault = Bolt.settings.defaultDriver == null, probe = probes["system"],
            onDefault = { Bolt.settings.defaultDriver = null; refresh++ },
            onTest = { probe("system", null) }, onDelete = null,
        )
        drivers.forEach { d ->
            Spacer(Modifier.height(10.dp))
            DriverCard(
                title = d.meta.name,
                subtitle = listOf(d.meta.vendor, d.meta.driverVersion, d.meta.libraryName).filter { it.isNotBlank() }.joinToString(" · "),
                isDefault = Bolt.settings.defaultDriver == d.meta.id, probe = probes[d.meta.id],
                onDefault = { Bolt.settings.defaultDriver = d.meta.id; refresh++ },
                onTest = { probe(d.meta.id, d) },
                onDelete = { Bolt.drivers.delete(d.meta.id); refresh++ },
            )
        }
        Spacer(Modifier.height(32.dp))
    }
}

@Composable
private fun DriverCard(
    title: String, subtitle: String, isDefault: Boolean, probe: String?,
    onDefault: () -> Unit, onTest: () -> Unit, onDelete: (() -> Unit)?,
) {
    GlassPanel(Modifier.fillMaxWidth()) {
        Column {
            Text(title + if (isDefault) "  · PREDEFINITO" else "", style = MaterialTheme.typography.titleMedium,
                color = if (isDefault) Ps2.Ok else Ps2.Ice)
            if (subtitle.isNotBlank()) Text(subtitle, style = MaterialTheme.typography.labelSmall, color = Ps2.Dim)
            probe?.let { Spacer(Modifier.height(6.dp)); Text(it, style = MaterialTheme.typography.bodyMedium, color = if (it.startsWith("✓")) Ps2.Ok else if (it.startsWith("✗")) Ps2.Bad else Ps2.Dim) }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Ps2Button("Test", onTest)
                if (!isDefault) Ps2Button("Predefinito", onDefault)
                onDelete?.let { Ps2Button("Elimina", it, accent = Ps2.Bad) }
            }
        }
    }
}
