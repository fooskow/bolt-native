package dev.boltnative.diag

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import dev.boltnative.Bolt
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * What happened when a game closed by itself: Android's record of how Bolt's game processes ended
 * (native crash with its backtrace, signal, out of memory, ANR), the engine's own log file and
 * Bolt's recent logcat lines, in one text to read or send.
 */
object CrashReport {

    private val fmt = SimpleDateFormat("dd/MM HH:mm:ss", Locale.ITALY)

    fun build(context: Context, gameId: String): String = buildString {
        val game = Bolt.catalog.game(gameId)
        val inst = Bolt.library.get(gameId)
        appendLine("Bolt Native — rapporto diagnostico: ${game?.title ?: gameId}")
        appendLine("Dispositivo: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), ${soc()}")
        runCatching {
            val pi = context.packageManager.getPackageInfo(context.packageName, 0)
            appendLine("Bolt ${pi.versionName}")
        }
        appendLine("Motore: ${game?.engine} · disco: ${inst?.serial} ${inst?.version ?: ""} · stato: ${inst?.state}")
        inst?.failure?.let { appendLine("Ultimo errore del porting: $it") }
        appendLine()
        appendLine("== Uscite dei processi di gioco (Android) ==")
        append(exits(context))
        appendLine()
        game?.let { g ->
            appendLine("== Log del motore ==")
            append(engineLog(context, g.engine, gameId))
            appendLine()
        }
        if (game?.engine == "safehouse") {
            // SafeHouse's games print to logcat under the tag "SafeHouse" (platform/android/android_app.cpp):
            // renderer, driver, shader and level messages.
            appendLine("== Output del gioco (SafeHouse) ==")
            append(logcatTag("SafeHouse", 400))
            appendLine()
        }
        appendLine("== Logcat recente di Bolt ==")
        append(logcat())
    }

    private fun soc(): String = if (Build.VERSION.SDK_INT >= 31) Build.SOC_MODEL else ""

    private fun exits(context: Context): String {
        if (Build.VERSION.SDK_INT < 30) return "(serve Android 11+)\n"
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val list = runCatching { am.getHistoricalProcessExitReasons(null, 0, 12) }.getOrDefault(emptyList())
        val games = list.filter { it.processName.contains(":") }
        if (games.isEmpty()) return "Nessuna uscita registrata per i processi di gioco.\n"
        return buildString {
            games.take(6).forEach { e ->
                appendLine("${fmt.format(Date(e.timestamp))} · ${e.processName} · ${reason(e.reason)} · stato ${e.status}" +
                    (e.description?.let { " · $it" } ?: ""))
                if (Build.VERSION.SDK_INT >= 31 &&
                    (e.reason == ApplicationExitInfo.REASON_CRASH_NATIVE || e.reason == ApplicationExitInfo.REASON_ANR)
                ) {
                    val trace = runCatching { e.traceInputStream?.use { it.readBytes() } }.getOrNull()
                    if (trace != null) {
                        appendLine("  backtrace:")
                        // A native crash's tombstone is a protobuf: its readable strings carry the signal,
                        // the abort message and every frame's library and function.
                        printable(trace).lines().filter { it.isNotBlank() }.take(120).forEach { appendLine("    $it") }
                    }
                }
            }
        }
    }

    private fun reason(r: Int) = when (r) {
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "CRASH NATIVO"
        ApplicationExitInfo.REASON_CRASH -> "crash Java"
        ApplicationExitInfo.REASON_ANR -> "ANR (bloccato)"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "memoria esaurita"
        ApplicationExitInfo.REASON_SIGNALED -> "terminato da segnale"
        ApplicationExitInfo.REASON_EXIT_SELF -> "uscito da solo"
        ApplicationExitInfo.REASON_USER_REQUESTED -> "chiuso dall'utente"
        ApplicationExitInfo.REASON_OTHER -> "altro"
        else -> "motivo $r"
    }

    /** Runs of printable text in a binary blob (like `strings`). */
    internal fun printable(bytes: ByteArray, min: Int = 5): String {
        val out = StringBuilder()
        val run = StringBuilder()
        for (b in bytes) {
            val c = b.toInt() and 0xff
            if (c in 0x20..0x7e) run.append(c.toChar()) else {
                if (run.length >= min) out.append(run).append('\n')
                run.setLength(0)
            }
        }
        if (run.length >= min) out.append(run).append('\n')
        return out.toString()
    }

    private fun engineLog(context: Context, engine: String, gameId: String): String {
        if (engine == "safehouse") {
            val f = File(context.filesDir, "bolt-safehouse.log")
            if (f.exists()) return "${f.path}\n" + f.readLines().takeLast(150).joinToString("\n") + "\n"
        }
        val dirs = listOf(
            Bolt.library.engineDir(engine, gameId).resolve("log"),
            Bolt.library.configDir(gameId),
            Bolt.library.engineDir(engine, gameId),
        )
        val files = dirs.filter { it.isDirectory }
            .flatMap { d -> d.walkTopDown().maxDepth(3).filter { it.isFile && (it.extension == "log" || it.name.endsWith(".txt")) }.toList() }
            .filterNot { it.name.startsWith("setup") }
            .filterNot { f -> listOf("decompiler_out", "iso_data", "/out/", "goal_src").any { it in f.path } }
            .distinct()
        // The game's own log (what happened at launch) and the newest setup log of the engine.
        val game = files.filterNot { it.name.startsWith("extractor") }.maxByOrNull { it.lastModified() }
        val setup = files.filter { it.name.startsWith("extractor") }.maxByOrNull { it.lastModified() }
        val picked = listOfNotNull(game, setup)
        if (picked.isEmpty()) return "Nessun file di log del motore trovato.\n"
        return picked.joinToString("\n") { f ->
            val lines = runCatching { f.readLines() }.getOrDefault(emptyList())
            "${f.path} (${fmt.format(Date(f.lastModified()))})\n" + lines.takeLast(if (f == game) 150 else 60).joinToString("\n") + "\n"
        }
    }

    private fun logcat(): String = runCatching {
        val p = ProcessBuilder("logcat", "-d", "-t", "400", "-v", "time").redirectErrorStream(true).start()
        val text = p.inputStream.bufferedReader().readText()
        p.waitFor()
        text.lines().filter { l ->
            listOf("SDL", "OpenGOAL", "Bolt", "DEBUG", "libc", "AndroidRuntime", "F/", "E/", "safehouse", "SafeHouse")
                .any { l.contains(it) }
        }.takeLast(200).joinToString("\n") + "\n"
    }.getOrDefault("(logcat non leggibile)\n")

    private fun logcatTag(tag: String, lines: Int): String = runCatching {
        val p = ProcessBuilder("logcat", "-d", "-v", "time", "-s", "$tag:V").redirectErrorStream(true).start()
        val text = p.inputStream.bufferedReader().readText()
        p.waitFor()
        text.lines().filter { it.isNotBlank() && !it.startsWith("-----") }.takeLast(lines).joinToString("\n") + "\n"
    }.getOrDefault("(logcat non leggibile)\n")

    fun save(context: Context, gameId: String, text: String): File =
        File(context.cacheDir, "bolt-report-$gameId.txt").apply { writeText(text) }
}
