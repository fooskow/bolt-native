package dev.boltnative.game

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import dev.boltnative.Bolt
import dev.boltnative.catalog.Game
import dev.boltnative.drivers.DriverManager
import dev.boltnative.engine.EngineInstaller
import dev.boltnative.engine.OpenRacActions
import dev.boltnative.library.InstalledGame
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.zip.ZipInputStream

/**
 * Builds the Intent that starts a game: EngineActivity in the ":game" process with the engine
 * library, its command line and its environment, the same contract OpenRAC's own GameActivity
 * uses (library + arguments + NAME=VALUE environment).
 */
class LaunchPlanner(private val context: Context) {

    companion object {
        /** The hosted launcher's output (SafeHouse), written by engines/safehouse/patch_android.py. */
        const val HOSTED_PROGRESS_FILE = "bolt-safehouse.log"
    }

    sealed interface Plan {
        data class Native(val intent: Intent, val notice: String?) : Plan
        data class External(val intent: Intent, val profileHint: String) : Plan
        data class NotReady(val reason: String) : Plan
        /** An engine hosted in Bolt's APK (SafeHouse): its own activity, started headless. */
        data class Hosted(val intent: Intent, val notice: String?) : Plan
    }

    fun plan(game: Game, inst: InstalledGame): Plan {
        if (game.tier == dev.boltnative.catalog.Tier.SOON) return Plan.NotReady(game.status)
        val engine = Bolt.engines[game.engine] ?: return Plan.NotReady("Motore ${game.engine} sconosciuto")
        if (engine.external) return externalPlan(game, inst)
        val launch = engine.launch ?: return Plan.NotReady("${engine.name} non ha un comando di avvio")

        // Driver choice, with crash fallback.
        val guard = CrashGuard(context)
        var override = inst.driverOverride
        var notice: String? = null
        if (engine.customDriver) {
            val chosen = Bolt.drivers.resolveFor(override)?.meta?.id ?: DriverManager.SYSTEM
            val verdict = guard.beforeLaunch(game.id, chosen)
            if (verdict.crashed && verdict.fallbackDriver != null) {
                override = verdict.fallbackDriver
                guard.beforeLaunch(game.id, override) // re-stamp the marker with the driver used now
                notice = "L'ultimo avvio con «${verdict.crashedDriver}» si è chiuso: uso «$override», che funzionava."
            }
        } else {
            guard.beforeLaunch(game.id, DriverManager.SYSTEM)
        }
        val effective = inst.copy(driverOverride = override)

        val installer = EngineInstaller(context)
        val ph = installer.placeholders(game, effective, installer.isoPathFor(effective, engine) ?: effective.discPath)

        var engineEnv = emptyMap<String, String>()
        val args: List<String> = (if (engine.actionsFile != null) {
            val bundle = installer.ensureOpenRacBundle()
            val root = installer.ensureOpenRacRoot(game.id, bundle)
            engineEnv = installer.openRacEnv(bundle, root)
            val actions = OpenRacActions(File(bundle, "launcher/actions.json").readText())
            val upstream = actions.playArgs(game.engineGame!!, inst.version ?: "", root.path, launch.action ?: "play")
                ?: return Plan.NotReady("OpenRAC non sa avviare ${game.engineGame}/${inst.version}")
            installMods(launch.mods, Bolt.library.dataDir(game.id))
            ph.expandAll(upstream)
        } else {
            ph.expandAll(launch.args)
        }) + applyOptions(game, engine, effective)
        val env = engineEnv + ph.expandEnv(launch.env) + mapOf(
            "BOLT_GAME" to game.id,
            "BOLT_TARGET_FPS" to inst.targetFps.toString(),
        )
        val libName = ph.expand(launch.library)
        if (!File(context.applicationInfo.nativeLibraryDir, "lib$libName.so").exists()) {
            return Plan.NotReady("Il motore ${engine.name} non è incluso in questa build dell'APK (lib$libName.so)")
        }
        val intent = Intent(context, EngineActivity::class.java)
            .putExtra(EngineActivity.EXTRA_GAME, game.id)
            .putExtra(EngineActivity.EXTRA_LIBRARY, libName)
            .putExtra(EngineActivity.EXTRA_ARGUMENTS, args.toTypedArray())
            .putExtra(EngineActivity.EXTRA_ENVIRONMENT, env.map { "${it.key}=${it.value}" }.toTypedArray())
            .putExtra(EngineActivity.EXTRA_DRIVER, override ?: Bolt.settings.defaultDriver ?: DriverManager.SYSTEM)
            .putExtra(EngineActivity.EXTRA_PROFILE, inst.profile)
            .putExtra(EngineActivity.EXTRA_COMPANION, if (Bolt.settings.showCompanion) game.companion else null)
            .putExtra(EngineActivity.EXTRA_TELEMETRY, Bolt.library.telemetryFile(game.id).path)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return Plan.Native(intent, notice)
    }

    /**
     * The game page's options (frame rate, profile) written into the engine's own settings right
     * before each start (EngineSettings): they apply at every launch, before or after the port.
     * Returns extra arguments for engines that take their settings file on the command line.
     */
    private fun applyOptions(game: Game, engine: dev.boltnative.engine.EngineSpec, inst: InstalledGame): List<String> {
        val o = dev.boltnative.engine.EngineSettings.Options(inst.targetFps, inst.profile, inst.renderer, inst.language)
        val es = dev.boltnative.engine.EngineSettings
        val key = game.engineGame ?: game.id
        // The PS2 button map for this game, read by every SDL game activity (ButtonRemap).
        runCatching { dev.boltnative.input.ButtonRemap.writeActive(context, Bolt.settings.buttonsFor(game.id)) }
        // Which game is running, for the in-game menu (and live button-map changes); a new launch
        // replaces any game left paused.
        dev.boltnative.ingame.InGameMenu.writeActiveGame(context, game.id)
        dev.boltnative.ingame.PausedGame.clear(context)
        when (engine.id) {
            "opengoal", "opengoal2" ->
                es.edit(File(Bolt.library.configDir(game.id), "OpenGOAL/$key/settings/pc-settings.gc"), create = false) { es.openGoal(it, o) }
            "openrac" -> {
                val f = File(Bolt.library.dataDir(game.id), "openrac-settings.ini")
                es.edit(f, create = true) { es.openRac(it, o) }
                return listOf("--settings", f.path)
            }
            "twinpocket" -> {
                val dir = File(context.filesDir, "game")
                val f = if (File(dir, "ps2r.ini").exists()) File(dir, "ps2r.ini") else File(dir, "userdata/ps2r.ini")
                es.edit(f, create = true) { es.twinPocket(it, o) }
            }
            "safehouse" -> {
                val base = File(context.filesDir, "config/SafeHouse")
                val f = if (key == "sly1") File(base, "Settings.ini") else File(base, "$key/Settings.ini")
                es.edit(f, create = true) { es.safeHouse(it, o, rendererChoice = key != "sly1") }
                // The game's Vulkan driver (Bolt's driver packages, shared with SafeHouse).
                runCatching {
                    val d = Bolt.drivers.resolveFor(inst.driverOverride)
                    es.safeHouseDriver(context.filesDir, d?.meta?.id, d?.meta?.libraryName, d?.meta?.name)
                }
            }
        }
        return emptyList()
    }

    /** True when the hosted engine was built into this APK. */
    fun hostedIncluded(engine: dev.boltnative.engine.EngineSpec): Boolean {
        val h = engine.hosted ?: return false
        return File(context.applicationInfo.nativeLibraryDir, "lib${h.library}.so").exists()
    }

    /**
     * The hosted engine has a finished installation of this game: its folder (installedDir, or the
     * same name with a region suffix: installations/sly2-pal) holds files.
     */
    fun hostedInstalled(game: Game, engine: dev.boltnative.engine.EngineSpec): Boolean {
        val h = engine.hosted ?: return false
        val key = game.engineGame ?: game.id
        val dir = File(context.filesDir, h.installedDir.replace("\${GAME}", key))
        val parent = dir.parentFile ?: return false
        return parent.listFiles()?.any { f ->
            f.isDirectory && (f.name == dir.name || f.name.startsWith(dir.name + "-")) &&
                !f.name.endsWith("-languages") && File(f, "installation.json").isFile
        } == true
    }

    /** Installs the game with the hosted engine's own installer, from the disc Bolt imported. */
    fun hostedInstall(game: Game, inst: InstalledGame): Plan = hostedPlan(game, inst, install = true)

    /** Starts the game through the hosted engine's launcher program (`--play`). */
    fun hostedPlay(game: Game, inst: InstalledGame): Plan = hostedPlan(game, inst, install = false)

    /** The hosted engine's settings screen (its own launcher UI, inside Bolt). */
    fun hostedSettings(engine: dev.boltnative.engine.EngineSpec): Intent? {
        val activity = engine.hosted?.settingsActivity ?: return null
        if (!hostedIncluded(engine)) return null
        return Intent().setClassName(context, activity).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    private fun hostedPlan(game: Game, inst: InstalledGame, install: Boolean): Plan {
        val engine = Bolt.engines[game.engine] ?: return Plan.NotReady("Motore ${game.engine} sconosciuto")
        val h = engine.hosted ?: return Plan.NotReady("${engine.name} non è un motore ospitato")
        if (!hostedIncluded(engine)) {
            return Plan.NotReady("Il motore ${engine.name} non è incluso in questa build dell'APK (lib${h.library}.so)")
        }
        val installer = EngineInstaller(context)
        val iso = installer.isoPathFor(inst, engine) ?: inst.discPath
        if (install && !File(iso).isFile) return Plan.NotReady("Il disco non è ancora pronto: premi «Prepara disco»")
        val ph = installer.placeholders(game, inst, iso)
        if (!install) applyOptions(game, engine, inst)
        val args = ph.expandAll(if (install) h.install else h.play)
        val intent = Intent().setClassName(context, h.activity)
            .putExtra("arguments", args.toTypedArray())
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (install) File(context.filesDir, HOSTED_PROGRESS_FILE).writeText("")
        val notice = if (install)
            "Installazione di ${game.title} avviata: converte i dati del disco (5-15 minuti, 5-8 GB). Segui l'avanzamento qui."
        else null
        return Plan.Hosted(intent, notice)
    }

    /**
     * Tier C games open in the emulator app the user picked (ARMSX2). Bolt never guesses its
     * package: the first time it asks Android for a chooser and remembers the answer.
     */
    private fun externalPlan(game: Game, inst: InstalledGame): Plan {
        val uri: Uri = FileProvider.getUriForFile(context, "${context.packageName}.discs", File(inst.discPath))
        val view = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/octet-stream")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        val pkg = Bolt.settings.emulatorPackage
        val intent = if (pkg != null) view.setPackage(pkg) else Intent.createChooser(view, "Apri ${game.title} con…")
        val hint = when (inst.profile) {
            "eco" -> "Profilo consigliato: Vulkan, risoluzione 2x, limite 30 fps, mipmap base"
            "performance" -> "Profilo consigliato: Vulkan, risoluzione 3x, 60 fps"
            else -> "Profilo consigliato: Vulkan, risoluzione 2x, 60 fps (30 se scalda)"
        }
        return Plan.External(intent, hint)
    }

    /**
     * Installs Bolt's OpenRAC mods (assets/engines/mods/<id>.zip, packaged by the SDK's
     * package_mod.py with the android-arm64 build) into <data>/plugins/<id>/ and enables them in
     * plugins.json, keeping the player's other mods and their order.
     * Native libraries are made read-only: Android 14 refuses to load writable app code.
     */
    private fun installMods(ids: List<String>, data: File) {
        if (ids.isEmpty()) return
        val plugins = File(data, "plugins").apply { mkdirs() }
        for (id in ids) {
            val asset = "engines/mods/$id.zip"
            val dest = File(plugins, id)
            runCatching {
                context.assets.open(asset).use { input ->
                    dest.deleteRecursively()
                    ZipInputStream(input.buffered()).use { zip ->
                        while (true) {
                            val e = zip.nextEntry ?: break
                            // package_mod.py archives are flat (openrac-mod.json, lib/<platform>/...);
                            // tolerate a leading "<id>/" folder from hand-made zips.
                            val rel = if (e.name.startsWith("$id/")) e.name.removePrefix("$id/") else e.name
                            val out = File(dest, rel).canonicalFile
                            if (!out.path.startsWith(dest.canonicalPath)) continue
                            if (e.isDirectory) out.mkdirs() else {
                                out.parentFile?.mkdirs()
                                out.outputStream().use { zip.copyTo(it) }
                                if (out.name.endsWith(".so")) out.setReadOnly()
                            }
                        }
                    }
                }
            }
        }
        val json = File(plugins, "plugins.json")
        val root = runCatching { JSONObject(json.readText()) }.getOrElse { JSONObject().put("format", 1).put("mods", JSONArray()) }
        val mods = root.optJSONArray("mods") ?: JSONArray().also { root.put("mods", it) }
        val present = (0 until mods.length()).map { mods.getJSONObject(it).optString("id") }.toSet()
        for (id in ids) if (id !in present) mods.put(JSONObject().put("id", id).put("enabled", true).put("settings", JSONObject()))
        json.writeText(root.toString(2))
    }
}
