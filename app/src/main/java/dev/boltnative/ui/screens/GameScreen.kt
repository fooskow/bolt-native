package dev.boltnative.ui.screens

import android.content.ActivityNotFoundException
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.Composable
import kotlinx.coroutines.delay
import androidx.compose.runtime.LaunchedEffect
import dev.boltnative.catalog.Tier
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.boltnative.Bolt
import dev.boltnative.build.SetupWorker
import dev.boltnative.catalog.Game
import dev.boltnative.drivers.DriverManager
import dev.boltnative.game.LaunchPlanner
import dev.boltnative.library.DiscImporter
import dev.boltnative.library.InstallState
import dev.boltnative.ui.ps2.GlassPanel
import dev.boltnative.ui.ps2.Ps2Button
import dev.boltnative.ui.ps2.SaveCube
import dev.boltnative.ui.ps2.TierBadge
import dev.boltnative.ui.ps2.stateLabel
import dev.boltnative.ui.rememberLibraryVersion
import dev.boltnative.ui.theme.Ps2
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun GameScreen(gameId: String, onBack: () -> Unit, onButtons: () -> Unit = {}) {
    val game = Bolt.catalog.game(gameId) ?: return
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val version = rememberLibraryVersion()
    val inst = remember(version) { Bolt.library.get(gameId) }
    val engine = Bolt.engines[game.engine]
    val accent = Color(Bolt.catalog.series.firstOrNull { it.id == game.series }?.accent ?: 0xFF7FD3FFL)

    var importProgress by remember { mutableStateOf<Float?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var unknown by remember { mutableStateOf<DiscImporter.Result.Unknown?>(null) }
    var showLog by remember { mutableStateOf(false) }
    var report by remember { mutableStateOf<String?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            importProgress = 0f
            val result = withContext(Dispatchers.IO) {
                DiscImporter(ctx, Bolt.library, Bolt.catalog).import(uri) { done, total ->
                    if (total > 0) importProgress = done.toFloat() / total
                    true
                }
            }
            importProgress = null
            when (result) {
                is DiscImporter.Result.Matched -> {
                    DiscImporter(ctx, Bolt.library, Bolt.catalog).register(result.game, result.version, result.identity, result.disc)
                    message = if (result.game.id == gameId) "Disco riconosciuto: ${result.identity.serial}"
                    else "Questo è ${result.game.title} (${result.identity.serial}): l'ho aggiunto lì."
                }
                is DiscImporter.Result.Unknown -> unknown = result
                is DiscImporter.Result.Failed -> message = result.reason
            }
        }
    }


    var resumes by remember { mutableStateOf(0) }
    LifecycleResumeEffect(Unit) {
        resumes++
        onPauseOrDispose { }
    }

    // A hosted install (SafeHouse) runs in its own process behind Bolt: follow its progress events.
    val installing = HostedInstalls.running.containsKey(gameId)
    var hostedProgress by remember { mutableStateOf<dev.boltnative.engine.HostedProgress?>(null) }
    LaunchedEffect(installing) {
        if (!installing) return@LaunchedEffect
        val file = java.io.File(ctx.filesDir, LaunchPlanner.HOSTED_PROGRESS_FILE)
        while (true) {
            val p = withContext(Dispatchers.IO) { runCatching { dev.boltnative.engine.HostedProgress.parse(file.readText()) }.getOrNull() }
            hostedProgress = p
            if (p?.done == true) {
                HostedInstalls.end(gameId)
                p.error?.let { message = "Installazione non riuscita: $it" }
                resumes++
                break
            }
            delay(500)
        }
    }
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 20.dp).verticalScroll(rememberScrollState())) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Indietro", tint = Ps2.Crystal) }
            Text(game.title, style = MaterialTheme.typography.titleLarge, color = Ps2.Ice, modifier = Modifier.weight(1f))
            TierBadge(game)
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            Box(Modifier.width(150.dp).height(208.dp), contentAlignment = Alignment.Center) {
                dev.boltnative.covers.GameCover(
                    game,
                    Modifier.fillMaxSize().clip(androidx.compose.foundation.shape.RoundedCornerShape(10.dp)),
                ) { SaveCube(accent, Modifier.size(140.dp), spinning = inst?.state == InstallState.READY) }
            }
            Column(Modifier.weight(1f)) {
                val (label, color) = stateLabel(inst)
                Text(label.uppercase(), style = MaterialTheme.typography.labelLarge, color = color)
                Spacer(Modifier.height(6.dp))
                Text(
                    "${engine?.name ?: game.engine} · ${game.tier.description} · ${game.year}",
                    style = MaterialTheme.typography.labelSmall, color = Ps2.Dim,
                )
                Spacer(Modifier.height(10.dp))
                Text(game.status, style = MaterialTheme.typography.bodyMedium, color = Ps2.Ice)
                game.why?.let {
                    Spacer(Modifier.height(8.dp))
                    Text("Perché te lo consiglio: $it", style = MaterialTheme.typography.bodyMedium, color = Ps2.Crystal)
                }
                inst?.failure?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = Ps2.Bad)
                }
            }
        }
        // Hosted install progress (SafeHouse's installer events).
        if (installing) {
            Spacer(Modifier.height(12.dp))
            val hp = hostedProgress
            val pct = ((hp?.fraction ?: 0f).coerceIn(0f, 1f) * 100).toInt()
            Text(
                if (hp == null) "Installazione con SafeHouse: avvio…" else "Installazione · ${hp.label}" + (if (hp.fraction >= 0f) "  ·  $pct%" else ""),
                style = MaterialTheme.typography.labelSmall, color = Ps2.Ice,
            )
            Spacer(Modifier.height(4.dp))
            if (hp == null || hp.fraction < 0f) {
                LinearProgressIndicator(Modifier.fillMaxWidth().height(6.dp), color = accent)
            } else {
                LinearProgressIndicator(progress = { hp.fraction }, modifier = Modifier.fillMaxWidth().height(6.dp), color = accent)
            }
        }
        // Porting progress: which step, and how far, as the engine reports it.
        if (inst != null && (inst.state == InstallState.SETTING_UP || inst.state == InstallState.QUEUED)) {
            Spacer(Modifier.height(12.dp))
            val pct = (inst.progress.coerceIn(0f, 1f) * 100).toInt()
            Text(
                if (inst.state == InstallState.QUEUED) "In coda per il porting…"
                else "${inst.progressLabel ?: "Porting in corso…"}  ·  $pct% totale",
                style = MaterialTheme.typography.labelSmall, color = Ps2.Ice,
            )
            Spacer(Modifier.height(4.dp))
            if (inst.state == InstallState.QUEUED || inst.progress < 0f) {
                LinearProgressIndicator(Modifier.fillMaxWidth().height(6.dp), color = accent)
            } else {
                LinearProgressIndicator(
                    progress = { inst.progress.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(6.dp), color = accent,
                )
            }
        }
        // As in Peanuts Native: black out both screens while the port runs; it keeps going.
        val porting = installing || (inst != null && (inst.state == InstallState.SETTING_UP || inst.state == InstallState.QUEUED))
        if (porting) {
            Spacer(Modifier.height(10.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Ps2Button("Spegni schermi", { dev.boltnative.power.ScreensOffActivity.start(ctx) }, accent = accent)
                if (!dev.boltnative.power.KeepAwake.isExempt(ctx)) {
                    Ps2Button("Non sospendere Bolt", { dev.boltnative.power.KeepAwake.requestExemption(ctx) }, accent = Ps2.Dim)
                }
            }
            Text(
                "Il porting continua anche a schermi spenti, sia con questo tasto (doppio tocco o un tasto qualsiasi per riaccendere; " +
                    "si riaccendono da soli a fine porting) sia col tasto di accensione." +
                    (if (!dev.boltnative.power.KeepAwake.isExempt(ctx)) " Per sicurezza togli Bolt dall'ottimizzazione batteria." else ""),
                style = MaterialTheme.typography.labelSmall, color = Ps2.Dim, modifier = Modifier.padding(top = 6.dp),
            )
        }
        importProgress?.let {
            Spacer(Modifier.height(12.dp))
            Text("Copia del disco…", style = MaterialTheme.typography.labelSmall, color = Ps2.Dim)
            LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth(), color = accent)
        }
        Spacer(Modifier.height(16.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (game.tier != Tier.SOON) {
                Ps2Button(if (inst == null) "Importa disco" else "Cambia disco", { picker.launch(arrayOf("*/*")) })
            }
            if (inst != null && engine != null && game.tier != Tier.SOON) {
                val planner = remember { LaunchPlanner(ctx) }
                fun startHosted(p: LaunchPlanner.Plan, install: Boolean = false) {
                    when (p) {
                        is LaunchPlanner.Plan.Hosted -> {
                            p.notice?.let { Toast.makeText(ctx, it, Toast.LENGTH_LONG).show() }
                            ctx.startActivity(p.intent)
                            if (install) {
                                // The installer keeps running behind Bolt (SafeHouse does not pause its launcher):
                                // come back to this page and show its progress instead of a dark screen.
                                HostedInstalls.begin(ctx, gameId)
                                android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                                    ctx.startActivity(
                                        android.content.Intent(ctx, dev.boltnative.ui.MainActivity::class.java)
                                            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                                    )
                                }, 1500)
                            }
                        }
                        is LaunchPlanner.Plan.NotReady -> message = p.reason
                        else -> {}
                    }
                }
                when {
                    // SafeHouse (Sly): Bolt's own porting runs SafeHouse's extractor (progress, log, screens off),
                    // then Bolt starts the game through SafeHouse's launcher program, all inside Bolt.
                    engine.hosted != null && inst.state == InstallState.READY -> key(resumes) {
                        if (planner.hostedInstalled(game, engine)) {
                            Ps2Button("Gioca", { startHosted(planner.hostedPlay(game, inst)) }, accent = accent)
                            Ps2Button("Reinstalla", { SetupWorker.enqueue(ctx, gameId, now = true) }, accent = Ps2.Dim)
                        } else {
                            Ps2Button("Installa gioco", { SetupWorker.enqueue(ctx, gameId, now = true) }, accent = accent)
                        }
                        planner.hostedSettings(engine)?.let { settings ->
                            Ps2Button("Impostazioni SafeHouse", { ctx.startActivity(settings) }, accent = Ps2.Dim)
                        }
                    }
                    engine.external -> Ps2Button("Gioca (ARMSX2)", {
                        when (val p = LaunchPlanner(ctx).plan(game, inst)) {
                            is LaunchPlanner.Plan.External -> try {
                                ctx.startActivity(p.intent)
                                message = p.profileHint
                            } catch (_: ActivityNotFoundException) {
                                message = "Nessuna app di emulazione PS2 installata: installa ARMSX2"
                            }
                            is LaunchPlanner.Plan.NotReady -> message = p.reason
                            else -> {}
                        }
                    }, accent = accent)
                    inst.state == InstallState.READY -> Ps2Button("Gioca", {
                        when (val p = LaunchPlanner(ctx).plan(game, inst)) {
                            is LaunchPlanner.Plan.Native -> {
                                p.notice?.let { Toast.makeText(ctx, it, Toast.LENGTH_LONG).show() }
                                ctx.startActivity(p.intent)
                            }
                            is LaunchPlanner.Plan.NotReady -> message = p.reason
                            else -> {}
                        }
                    }, accent = accent)
                    inst.state == InstallState.QUEUED || inst.state == InstallState.SETTING_UP ->
                        Ps2Button("Annulla installazione", { SetupWorker.cancel(ctx, gameId) }, accent = Ps2.Warn)
                    else -> Ps2Button("Installa",
                        { SetupWorker.enqueue(ctx, gameId) }, accent = accent)
                }
                if (inst.state == InstallState.READY && !engine.external && engine.hosted == null) {
                    Ps2Button("Reinstalla", { SetupWorker.enqueue(ctx, gameId) }, accent = Ps2.Dim)
                }
                Ps2Button("Mappa tasti", onButtons, accent = Ps2.Dim)
                Ps2Button("Log", { showLog = !showLog; report = null }, accent = Ps2.Dim)
                Ps2Button("Rapporto crash", {
                    scope.launch {
                        val text = withContext(Dispatchers.IO) { dev.boltnative.diag.CrashReport.build(ctx, gameId) }
                        report = text
                        showLog = true
                        val cm = ctx.getSystemService(android.content.ClipboardManager::class.java)
                        cm.setPrimaryClip(android.content.ClipData.newPlainText("Bolt Native", text))
                        val file = withContext(Dispatchers.IO) { dev.boltnative.diag.CrashReport.save(ctx, gameId, text) }
                        val uri = androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".discs", file)
                        val send = android.content.Intent(android.content.Intent.ACTION_SEND)
                            .setType("text/plain")
                            .putExtra(android.content.Intent.EXTRA_STREAM, uri)
                            .putExtra(android.content.Intent.EXTRA_TEXT, text.take(60000))
                            .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        // The grant reaches the app picked in the chooser only through ClipData.
                        send.clipData = android.content.ClipData.newRawUri("bolt-report", uri)
                        Toast.makeText(ctx, "Rapporto copiato negli appunti", Toast.LENGTH_SHORT).show()
                        val chooser = android.content.Intent.createChooser(send, "Invia il rapporto")
                            .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        runCatching { ctx.startActivity(chooser) }
                    }
                }, accent = Ps2.Dim)
                // As in Peanuts Native: start this game straight from the home screen or a frontend.
                Ps2Button("Crea collegamento", {
                    message = if (dev.boltnative.game.ShortcutActivity.pin(ctx, game))
                        "Collegamento richiesto: confermalo sulla schermata home o nel frontend."
                    else "Questo launcher non accetta collegamenti: usa «Copia link per il frontend»."
                }, accent = Ps2.Dim)
                Ps2Button("Copia link per il frontend", {
                    val clip = ctx.getSystemService(android.content.ClipboardManager::class.java)
                    val link = dev.boltnative.game.ShortcutActivity.uriFor(game).toString()
                    clip?.setPrimaryClip(android.content.ClipData.newPlainText("Bolt Native", link))
                    message = "Copiato: $link — nel frontend usa un'azione \"apri link\" o il comando: " +
                        dev.boltnative.game.ShortcutActivity.amCommand(ctx, game)
                }, accent = Ps2.Dim)
            }
        }
        // What the port is doing, in plain words: why it waits, or the engine's latest output lines.
        if (inst != null && (inst.state == InstallState.QUEUED || inst.state == InstallState.SETTING_UP)) {
            var waiting by remember { mutableStateOf<List<String>>(emptyList()) }
            var workState by remember { mutableStateOf<String?>(null) }
            var tail by remember { mutableStateOf<List<String>>(emptyList()) }
            val queuedSince = remember(inst.state) { System.currentTimeMillis() }
            LaunchedEffect(inst.state) {
                val wm = androidx.work.WorkManager.getInstance(ctx)
                while (true) {
                    val infos = withContext(Dispatchers.IO) {
                        runCatching { wm.getWorkInfosForUniqueWork(SetupWorker.uniqueName(gameId)).get() }.getOrDefault(emptyList())
                    }
                    val live = infos.firstOrNull { !it.state.isFinished }
                    workState = live?.state?.name
                    if (live == null) {
                        // The library says queued/running but no work exists: the port stopped. Say so.
                        val failed = infos.firstOrNull { it.state == androidx.work.WorkInfo.State.FAILED }
                        val err = failed?.outputData?.getString("error")
                        Bolt.library.update(gameId) {
                            if (it.state == InstallState.QUEUED || it.state == InstallState.SETTING_UP)
                                it.copy(state = if (err != null) InstallState.FAILED else InstallState.NOT_SET_UP,
                                    failure = err ?: "Il porting si è fermato prima di finire: premi «Installa» per ripartire.")
                            else it
                        }
                        break
                    }
                    waiting = if (inst.state == InstallState.QUEUED) withContext(Dispatchers.IO) { SetupWorker.waitingFor(ctx, gameId) } else emptyList()
                    tail = withContext(Dispatchers.IO) {
                        runCatching { Bolt.library.logFile(gameId).readLines().filter { it.isNotBlank() }.takeLast(6) }.getOrDefault(emptyList())
                    }
                    delay(1000)
                }
            }
            Spacer(Modifier.height(8.dp))
            if (inst.state == InstallState.QUEUED) {
                val secs = (System.currentTimeMillis() - queuedSince) / 1000
                Text(
                    when {
                        waiting.isNotEmpty() -> "In coda, in attesa che: " + waiting.joinToString("; ")
                        secs > 15 -> "In coda da ${secs}s ma Android non l'ha ancora avviato (stato: ${workState ?: "?"}). Premi «Avvia subito»."
                        else -> "In coda: parte tra un attimo…"
                    },
                    style = MaterialTheme.typography.bodyMedium, color = Ps2.Warn,
                )
                Spacer(Modifier.height(6.dp))
                Ps2Button("Avvia subito", { SetupWorker.enqueue(ctx, gameId, now = true) }, accent = accent)
            }
            if (tail.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                GlassPanel(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(10.dp)) {
                        Text("ULTIME RIGHE DEL MOTORE", style = MaterialTheme.typography.labelSmall, color = Ps2.Dim)
                        tail.forEach {
                            Text(it.take(160), style = MaterialTheme.typography.labelSmall, color = Ps2.Ice, maxLines = 1)
                        }
                    }
                }
            }
        }
        message?.let {
            Spacer(Modifier.height(10.dp))
            Text(it, style = MaterialTheme.typography.bodyMedium, color = Ps2.Crystal)
        }
        if (inst != null) {
            Spacer(Modifier.height(18.dp))
            GameOptions(game, inst.profile, inst.targetFps, inst.driverOverride, engine?.customDriver == true, inst.renderer, inst.language)
        }
        if (game.boost.isNotEmpty()) {
            Spacer(Modifier.height(18.dp))
            GlassPanel(Modifier.fillMaxWidth()) {
                Column {
                    Text("POTENZIAMENTI BOLT  ·  ✓ fatto  → in lavorazione", style = MaterialTheme.typography.labelLarge, color = Ps2.Crystal)
                    Spacer(Modifier.height(8.dp))
                    game.boost.forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium, color = Ps2.Ice) }
                }
            }
        }
        if (showLog) {
            Spacer(Modifier.height(18.dp))
            val log = report ?: remember(version) { Bolt.library.logFile(gameId).takeIf { it.exists() }?.readText()?.takeLast(6000) ?: "Nessun log." }
            GlassPanel(Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
                Text(log, fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = Ps2.Dim,
                    modifier = Modifier.verticalScroll(rememberScrollState()))
            }
        }
        Spacer(Modifier.height(32.dp))
    }

    unknown?.let { u ->
        ManualAssociateDialog(u, onPick = { picked ->
            Bolt.library.rememberManualSerial(dev.boltnative.catalog.Catalog.normalizeSerial(u.identity.serial), picked.id)
            DiscImporter(ctx, Bolt.library, Bolt.catalog).register(picked, null, u.identity, u.disc)
            message = "Associato a ${picked.title}"
            unknown = null
        }, onDismiss = { unknown = null })
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun GameOptions(game: Game, profile: String, fps: Int, driverOverride: String?, customDriver: Boolean, renderer: String = "auto", language: String = "auto") {
    GlassPanel(Modifier.fillMaxWidth()) {
        Column {
            Text(
                "Valgono a ogni avvio: cambiale quando vuoi, prima o dopo il porting. Bolt le scrive nelle impostazioni del motore " +
                    "(frame rate del gioco, qualità) appena prima di farlo partire.",
                style = MaterialTheme.typography.labelSmall, color = Ps2.Dim,
            )
            Spacer(Modifier.height(10.dp))
            Text("PROFILO", style = MaterialTheme.typography.labelLarge, color = Ps2.Crystal)
            Spacer(Modifier.height(6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("eco" to "Eco (fresco)", "balanced" to "Bilanciato", "performance" to "Prestazioni").forEach { (id, label) ->
                    FilterChip(selected = profile == id, onClick = { Bolt.library.update(game.id) { it.copy(profile = id) } }, label = { Text(label) })
                }
            }
            Spacer(Modifier.height(12.dp))
            Text("FRAME RATE", style = MaterialTheme.typography.labelLarge, color = Ps2.Crystal)
            Spacer(Modifier.height(6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(30, 60).forEach { f ->
                    FilterChip(selected = fps == f, onClick = { Bolt.library.update(game.id) { it.copy(targetFps = f) } }, label = { Text("$f fps") })
                }
            }
            val slyKey = if (game.engine == "safehouse") game.engineGame ?: game.id else null
            if (slyKey != null && slyKey != "sly1") {
                // SafeHouse's [Graphics] Renderer for Sly 2/3: Vulkan (through the driver below) or OpenGL ES.
                Spacer(Modifier.height(12.dp))
                Text("RENDERER", style = MaterialTheme.typography.labelLarge, color = Ps2.Crystal)
                Spacer(Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("auto" to "Automatico", "vulkan" to "Vulkan", "opengl" to "OpenGL ES").forEach { (id, label) ->
                        FilterChip(selected = renderer == id, onClick = { Bolt.library.update(game.id) { it.copy(renderer = id) } }, label = { Text(label) })
                    }
                }
                Text("Artefatti grafici? Prova prima Vulkan con un driver Turnip qui sotto, poi OpenGL ES.",
                    style = MaterialTheme.typography.labelSmall, color = Ps2.Dim, modifier = Modifier.padding(top = 4.dp))
                // SafeHouse's [Language] Language: the game starts in that language, without the title's menu.
                Spacer(Modifier.height(12.dp))
                Text("LINGUA", style = MaterialTheme.typography.labelLarge, color = Ps2.Crystal)
                Spacer(Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("auto" to "Automatica", "Italian" to "Italiano", "English" to "English", "French" to "Français",
                        "German" to "Deutsch", "Spanish" to "Español").forEach { (id, label) ->
                        FilterChip(selected = language == id, onClick = { Bolt.library.update(game.id) { it.copy(language = id) } }, label = { Text(label) })
                    }
                }
                Text("Testi e voci in quella lingua da subito, se il disco ce l'ha (i dischi PAL sì; quello USA solo inglese). " +
                    "Automatica: la lingua del Thor, poi il menu lingue alla schermata del titolo.",
                    style = MaterialTheme.typography.labelSmall, color = Ps2.Dim, modifier = Modifier.padding(top = 4.dp))
            }
            if (slyKey == "sly1") {
                Spacer(Modifier.height(10.dp))
                Text("Sly 1 su Android disegna sempre in OpenGL ES (così è fatto SafeHouse): il driver Vulkan non lo riguarda.",
                    style = MaterialTheme.typography.bodyMedium, color = Ps2.Dim)
            } else if (customDriver) {
                Spacer(Modifier.height(12.dp))
                Text("DRIVER GPU", style = MaterialTheme.typography.labelLarge, color = Ps2.Crystal)
                Spacer(Modifier.height(6.dp))
                val drivers = Bolt.drivers.list()
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = driverOverride == null, onClick = { Bolt.library.update(game.id) { it.copy(driverOverride = null) } }, label = { Text("Predefinito") })
                    FilterChip(selected = driverOverride == DriverManager.SYSTEM, onClick = { Bolt.library.update(game.id) { it.copy(driverOverride = DriverManager.SYSTEM) } }, label = { Text("Sistema") })
                    drivers.forEach { d ->
                        FilterChip(selected = driverOverride == d.meta.id, onClick = { Bolt.library.update(game.id) { it.copy(driverOverride = d.meta.id) } }, label = { Text(d.meta.name) })
                    }
                }
            } else {
                Spacer(Modifier.height(10.dp))
                Text("Questo motore disegna in OpenGL ES: usa il driver di sistema (i Turnip esterni agiscono sul Vulkan).",
                    style = MaterialTheme.typography.bodyMedium, color = Ps2.Dim)
            }
        }
    }
}

@Composable
private fun ManualAssociateDialog(u: DiscImporter.Result.Unknown, onPick: (Game) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Quale gioco è?") },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                Text("Seriale ${u.identity.serial} (${u.identity.volume}) non è nel catalogo. Scegli il gioco: me lo ricordo per la prossima volta.",
                    style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(8.dp))
                Bolt.catalog.games.forEach { g ->
                    TextButton(onClick = { onPick(g) }, modifier = Modifier.fillMaxWidth()) {
                        Text(g.title, modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annulla") } },
    )
}

/** Hosted installs (SafeHouse) running in their own process, by game id, for this app session. */
object HostedInstalls {
    val running = androidx.compose.runtime.mutableStateMapOf<String, Long>()

    /**
     * Starts following a hosted install: Bolt holds a wake lock until SafeHouse reports the end, so
     * the install goes on with the screens off, and watches the progress file itself (not only the
     * game page) so the lock is let go even if the page is closed.
     */
    fun begin(context: android.content.Context, gameId: String) {
        val app = context.applicationContext
        running[gameId] = System.currentTimeMillis()
        dev.boltnative.power.KeepAwake.acquire(app, "hosted-$gameId")
        val file = java.io.File(app.filesDir, LaunchPlanner.HOSTED_PROGRESS_FILE)
        val started = System.currentTimeMillis()
        Thread {
            while (true) {
                Thread.sleep(2000)
                val p = runCatching { dev.boltnative.engine.HostedProgress.parse(file.readText()) }.getOrNull()
                val stale = System.currentTimeMillis() - file.lastModified() > 20 * 60 * 1000L &&
                    System.currentTimeMillis() - started > 20 * 60 * 1000L
                if (p?.done == true || stale || !running.containsKey(gameId)) break
            }
            end(gameId)
        }.apply { isDaemon = true; name = "bolt-hosted-$gameId" }.start()
    }

    fun end(gameId: String) {
        android.os.Handler(android.os.Looper.getMainLooper()).post { running.remove(gameId) }
        dev.boltnative.power.KeepAwake.release("hosted-$gameId")
    }
}
