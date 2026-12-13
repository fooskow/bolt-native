package dev.boltnative.build

import android.app.Notification
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dev.boltnative.Bolt
import dev.boltnative.R
import dev.boltnative.engine.EngineInstaller
import dev.boltnative.engine.ProcessRunner
import dev.boltnative.library.InstallState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Sets a game up in the background (WorkManager), as a foreground service so Android keeps it
 * alive and the user sees progress in a notification, like Peanuts' build queue.
 *
 * Heat and battery: a plan with heavy steps (GOAL compilation, light probes) is queued with
 * "requires charging" when the user wants that (default on), so the Thor never compiles on
 * battery. One setup runs at a time (unique work chain "bolt-setup").
 */
class SetupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        Bolt.init(applicationContext)
        val gameId = inputData.getString(KEY_GAME) ?: return@withContext Result.failure()
        val game = Bolt.catalog.game(gameId) ?: return@withContext Result.failure()
        val inst = Bolt.library.get(gameId) ?: return@withContext Result.failure()
        val engine = Bolt.engines[game.engine] ?: return@withContext Result.failure()
        val log = Bolt.library.logFile(gameId).apply { writeText("Bolt Native — setup di ${game.title}\n") }
        Bolt.library.update(gameId) {
            it.copy(state = InstallState.SETTING_UP, failure = null, progress = 0f, progressLabel = "Preparazione…")
        }
        // Progress for the game page: at most twice a second (the library is a JSON file).
        var lastPublish = 0L
        fun publish(fraction: Float, label: String, force: Boolean = false) {
            val now = System.currentTimeMillis()
            if (!force && now - lastPublish < 500) return
            lastPublish = now
            Bolt.library.update(gameId) { it.copy(progress = fraction, progressLabel = label) }
        }

        val installer = EngineInstaller(applicationContext)
        val runner = ProcessRunner(applicationContext)
        // The port keeps going with the screens off: a partial wake lock for the whole job.
        dev.boltnative.power.KeepAwake.acquire(applicationContext, "setup-$gameId")
        try {
            setForeground(foreground(game.title, "Preparazione…", 0))
            installer.ensureProjectBundle(game, engine)
            val plan = installer.plan(game, inst)
            // The disc conversion (when the engine needs a plain ISO) counts as one more step.
            val needsIso = installer.isoPathFor(inst, engine)?.let { !File(it).exists() } == true
            val total = plan.steps.size + (if (needsIso) 1 else 0)
            installer.ensureIso(inst, engine) { done, size ->
                if (size > 0) {
                    val f = done.toFloat() / size
                    setForegroundAsync(foreground(game.title, "Conversione del disco in ISO", (f * 100).toInt()))
                    publish(f / total.coerceAtLeast(1), "Passo 1/$total · Conversione del disco in ISO")
                }
                !isStopped
            }
            if (engine.hosted != null) {
                hostedInstall(game, inst, engine, installer, log, needsIso) { f, label -> publish(f, label) }
                Bolt.library.update(gameId) { it.copy(state = InstallState.READY, progress = 1f, progressLabel = null) }
                return@withContext Result.success()
            }
            val offset = if (needsIso) 1 else 0
            plan.steps.forEachIndexed { i, step ->
                if (isStopped) throw InterruptedException("annullato")
                val n = i + offset
                val label = "Passo ${n + 1}/$total · ${step.label}"
                setForeground(foreground(game.title, label, -1))
                publish(n.toFloat() / total, label, force = true)
                runner.run(
                    step = step,
                    args = plan.placeholders.expandAll(step.args),
                    env = plan.placeholders.expandEnv(step.env),
                    cwd = step.cwd?.let { File(plan.placeholders.expand(it)) },
                    log = log,
                    onLine = { line ->
                        // Engines print their own progress ("42%", "[12/80]"): use it when there.
                        ProgressParser.fraction(line)?.let { f ->
                            publish((n + f) / total, "$label · ${(f * 100).toInt()}%")
                            setForegroundAsync(foreground(game.title, label, ((n + f) / total * 100).toInt()))
                        }
                    },
                    isCancelled = { isStopped },
                )
            }
            Bolt.library.update(gameId) { it.copy(state = InstallState.READY, progress = 1f, progressLabel = null) }
            Result.success()
        } catch (e: InterruptedException) {
            Bolt.library.update(gameId) { it.copy(state = InstallState.NOT_SET_UP) }
            Result.failure()
        } catch (e: Exception) {
            val tail = (e as? ProcessRunner.StepFailed)?.tail?.let { "\n$it" } ?: ""
            log.appendText("\nERRORE: ${e.message}$tail\n")
            Bolt.library.update(gameId) { it.copy(state = InstallState.FAILED, failure = e.message) }
            Result.failure(workDataOf("error" to (e.message ?: "errore")))
        } finally {
            dev.boltnative.power.KeepAwake.release("setup-$gameId")
        }
    }

    /**
     * Sly with SafeHouse: Bolt starts SafeHouse's extractor service itself and reads its output, so the
     * install runs as Bolt's own porting (progress, log, screens off), not behind another window.
     */
    private suspend fun hostedInstall(
        game: dev.boltnative.catalog.Game,
        inst: dev.boltnative.library.InstalledGame,
        engine: dev.boltnative.engine.EngineSpec,
        installer: EngineInstaller,
        log: File,
        afterIso: Boolean,
        publish: (Float, String) -> Unit,
    ) {
        val host = dev.boltnative.engine.HostedExtractor.load()
            ?: throw IllegalStateException("SafeHouse non è incluso in questa build di Bolt")
        val sh = dev.boltnative.engine.SafeHouseSetup(applicationContext)
        val iso = installer.isoPathFor(inst, engine) ?: inst.discPath
        require(File(iso).isFile) { "Disco non trovato: $iso" }
        val serial = Bolt.catalog.match(inst.serial)?.serial
        val region = sh.regionKey(serial?.region)
        val key = game.engineGame ?: game.id
        val (args, target) = sh.arguments(game, inst, iso, region)
        val base = if (afterIso) 0.1f else 0f
        val writer = java.io.FileWriter(log, true).buffered()
        writer.write("\n$ cane-extractor ${args.joinToString(" ")}\n")
        writer.flush()
        setForeground(foreground(game.title, "Installazione con SafeHouse", -1))
        publish(base, "Installazione con SafeHouse · avvio dell'estrattore")
        val session = host.start(applicationContext, args)
        val tail = ArrayDeque<String>()
        var lastError: String? = null
        var stageLabel = "Avvio"
        var lastOverall = base
        var lastStage = ""
        var phase = 0
        val started = System.currentTimeMillis()
        val reader = Thread {
            runCatching {
                session.output.bufferedReader().useLines { lines ->
                    for (line in lines) {
                        writer.write(line); writer.newLine(); writer.flush()
                        val p = dev.boltnative.engine.HostedProgress.parse(line)
                        if (p != null) {
                            if (p.error != null) lastError = p.error
                            stageLabel = p.label
                            val pct = if (p.fraction >= 0f) " · ${(p.fraction * 100).toInt()}%" else ""
                            val overall = if (p.fraction >= 0f) base + (1f - base) * 0.98f * p.fraction else -1f
                            // SafeHouse reports each phase from 0 to 100%: the bar follows the current phase.
                            if (p.stage != lastStage) { lastStage = p.stage; phase++ }
                            if (overall >= 0f) lastOverall = overall
                            publish(lastOverall, "SafeHouse · fase $phase: ${p.label}$pct")
                            setForegroundAsync(foreground(game.title, "${p.label}$pct", if (p.fraction >= 0f) (p.fraction * 100).toInt() else -1))
                        } else if (line.isNotBlank()) {
                            synchronized(tail) { tail.addLast(line); while (tail.size > 30) tail.removeFirst() }
                            publish(lastOverall, "SafeHouse · fase $phase: $stageLabel · ${line.take(80)}")
                        }
                    }
                }
            }
        }.apply { isDaemon = true; start() }
        var code: Int? = null
        while (true) {
            code = session.waitFor(1000)
            if (!session.isAlive()) break
            if (isStopped) {
                session.cancel()
                reader.join(2000); writer.close()
                throw InterruptedException("annullato")
            }
        }
        reader.join(5000)
        val mins = (System.currentTimeMillis() - started) / 60000
        writer.write("\n[Bolt] estrattore terminato dopo ${mins} min, codice ${code ?: "nessuno"}${session.deathReason?.let { " ($it)" } ?: ""}\n")
        writer.close()
        if (code != 0 || !sh.installed(target)) {
            val why = lastError ?: session.deathReason
                ?: synchronized(tail) { tail.takeLast(3).joinToString(" · ") }.ifEmpty { "codice ${code ?: "?"}" }
            throw IllegalStateException("Installazione SafeHouse non riuscita: $why")
        }
        sh.recordInstall(key, region, target, iso)
        publish(1f, "Installazione con SafeHouse · completata")
    }

    private fun foreground(title: String, text: String, percent: Int): ForegroundInfo {
        val n: Notification = NotificationCompat.Builder(applicationContext, Bolt.CHANNEL_SETUP)
            .setSmallIcon(R.drawable.ic_bolt)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, percent.coerceAtLeast(0), percent < 0)
            .build()
        val id = 4000 + (inputData.getString(KEY_GAME)?.hashCode()?.and(0xFFF) ?: 0)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(id, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(id, n)
        }
    }

    companion object {
        const val KEY_GAME = "game"
        private const val CHAIN = "bolt-setup"

        /**
         * Queues one game's port. Each game has its own work (never chained behind another game's,
         * which could wait forever). `now`: no conditions at all, for "Avvia subito".
         */
        fun enqueue(context: Context, gameId: String, now: Boolean = false) {
            val game = Bolt.catalog.game(gameId) ?: return
            val inst = Bolt.library.get(gameId) ?: return
            val heavy = runCatching { EngineInstaller(context).plan(game, inst).heavy }.getOrDefault(true)
            val constraints = if (now) Constraints.NONE else Constraints.Builder()
                .setRequiresCharging(heavy && Bolt.settings.buildOnlyWhileCharging)
                .build()
            val req = OneTimeWorkRequestBuilder<SetupWorker>()
                .setConstraints(constraints)
                .setInputData(workDataOf(KEY_GAME to gameId))
                .addTag("setup-$gameId")
                .build()
            Bolt.library.update(gameId) {
                it.copy(state = InstallState.QUEUED, failure = null, progress = 0f, progressLabel = null)
            }
            WorkManager.getInstance(context).enqueueUniqueWork(uniqueName(gameId), ExistingWorkPolicy.REPLACE, req)
        }

        fun uniqueName(gameId: String) = "$CHAIN-$gameId"

        /**
         * At start: drops the old shared queue (a port could wait there behind another game forever)
         * and gives back every game the library says is queued or running but has no live work.
         */
        fun reconcile(context: Context) {
            val wm = WorkManager.getInstance(context)
            wm.cancelUniqueWork(CHAIN)
            for (g in Bolt.library.all()) {
                if (g.state != InstallState.QUEUED && g.state != InstallState.SETTING_UP) continue
                val infos = runCatching { wm.getWorkInfosForUniqueWork(uniqueName(g.gameId)).get() }.getOrDefault(emptyList())
                if (infos.none { !it.state.isFinished }) {
                    Bolt.library.update(g.gameId) {
                        it.copy(state = InstallState.NOT_SET_UP, progress = 0f, progressLabel = null,
                            failure = "Il porting precedente si era fermato: premi «Installa» per ripartire.")
                    }
                }
            }
        }

        /** Why a queued port has not started: the conditions it is waiting for, in words. */
        fun waitingFor(context: Context, gameId: String): List<String> {
            val game = Bolt.catalog.game(gameId) ?: return emptyList()
            val inst = Bolt.library.get(gameId) ?: return emptyList()
            val heavy = runCatching { EngineInstaller(context).plan(game, inst).heavy }.getOrDefault(true)
            val out = mutableListOf<String>()
            val battery = context.registerReceiver(null, android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED))
            val plugged = (battery?.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
            if (heavy && Bolt.settings.buildOnlyWhileCharging && !plugged) {
                out += "il Thor non è in carica (Impostazioni → «Installazioni pesanti solo in carica» è attivo)"
            }
            return out
        }

        fun cancel(context: Context, gameId: String) {
            WorkManager.getInstance(context).cancelUniqueWork(uniqueName(gameId))
            WorkManager.getInstance(context).cancelAllWorkByTag("setup-$gameId")
            Bolt.library.update(gameId) { it.copy(state = InstallState.NOT_SET_UP) }
        }
    }
}
