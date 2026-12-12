package dev.boltnative.engine

import android.content.Context
import dev.boltnative.Bolt
import dev.boltnative.catalog.Game
import dev.boltnative.core.NativeCore
import dev.boltnative.core.ProgressListener
import dev.boltnative.library.InstalledGame
import java.io.File
import java.util.zip.ZipInputStream

/**
 * Turns "this disc, this game" into a ready-to-play install: the engine's setup steps with Bolt's
 * placeholders filled in, plus the steps Bolt adds itself (ISO conversion, OpenRAC bundle unpack).
 * Used by SetupWorker (which owns scheduling, charging constraints and notifications).
 */
class EngineInstaller(private val context: Context) {

    data class Plan(val steps: List<SetupStep>, val placeholders: Placeholders, val heavy: Boolean)

    private val library get() = Bolt.library

    /** Placeholder values shared by setup and launch. */
    fun placeholders(game: Game, inst: InstalledGame, disc: String = inst.discPath): Placeholders {
        val engine = Bolt.engines[game.engine] ?: error("motore sconosciuto ${game.engine}")
        val driver = if (engine.customDriver) Bolt.drivers.resolveFor(inst.driverOverride) else null
        return Placeholders(
            mapOf(
                "DISC" to disc,
                "ENGINE_DIR" to library.engineDir(game.engine, game.id).path,
                "DATA" to library.dataDir(game.id).path,
                "CONFIG" to library.configDir(game.id).path,
                "NATIVE_LIB_DIR" to context.applicationInfo.nativeLibraryDir,
                "DRIVER_DIR" to (driver?.dir?.path ?: ""),
                "DRIVER_LIB" to (driver?.meta?.libraryName ?: ""),
                "TELEMETRY" to library.telemetryFile(game.id).path,
                "GAME" to (game.engineGame ?: game.id),
                "VERSION" to (inst.version ?: ""),
                "FPS" to inst.targetFps.toString(),
            )
        )
    }

    fun plan(game: Game, inst: InstalledGame): Plan {
        val engine = Bolt.engines[game.engine] ?: error("motore sconosciuto ${game.engine}")
        require(!engine.external) { "${engine.name} è un'app esterna: niente da installare" }
        val iso = isoPathFor(inst, engine)
        val ph = placeholders(game, inst, iso ?: inst.discPath)
        val steps = mutableListOf<SetupStep>()
        if (engine.actionsFile != null) {
            val bundle = ensureOpenRacBundle()
            val version = requireNotNull(inst.version) { "versione del disco sconosciuta per OpenRAC" }
            val root = ensureOpenRacRoot(game.id, bundle)
            val actions = OpenRacActions(File(bundle, "launcher/actions.json").readText())
            val env = openRacEnv(bundle, root)
            steps += actions.setupSteps(
                game = game.engineGame!!, version = version, wanted = engine.setupActions,
                root = root.path, python = File(root, "python/bin/python3").path,
                artifactProgram = File(root, "port/build/release/openrac-${game.engineGame}-$version").path,
            ).map { it.copy(env = env) }
            require(steps.isNotEmpty()) { "OpenRAC non ha passaggi Android per ${game.engineGame}/$version" }
        } else {
            steps += engine.setup
        }
        return Plan(steps, ph, steps.any { it.heavy })
    }

    /** The plain-ISO path an engine will read: the disc itself, or a converted copy. */
    fun isoPathFor(inst: InstalledGame, engine: EngineSpec): String? {
        if (!engine.needsIso) return null
        val disc = File(inst.discPath)
        val looksIso = disc.extension.equals("iso", ignoreCase = true)
        return if (looksIso) disc.path else File(library.discsDir, disc.nameWithoutExtension + ".iso").path
    }

    /** Converts the disc to ISO when the engine needs it and it is not one yet. */
    fun ensureIso(inst: InstalledGame, engine: EngineSpec, onProgress: (Long, Long) -> Boolean): String? {
        val target = isoPathFor(inst, engine) ?: return null
        if (target == inst.discPath || File(target).exists()) return target
        val err = NativeCore.convertToIso(inst.discPath, target, ProgressListener { d, t -> onProgress(d, t) })
        if (err != null) throw IllegalStateException("Conversione in ISO fallita: $err")
        return target
    }

    /** Unpacks the engine's project bundle into its folder for this game, once per APK version. */
    fun ensureProjectBundle(game: Game, engine: EngineSpec) {
        val asset = engine.projectBundle ?: return
        val dir = library.engineDir(game.engine, game.id)
        val stamp = File(dir, ".bolt-bundle")
        val want = context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime.toString()
        if (stamp.exists() && stamp.readText() == want) return
        unzipAsset(asset, dir)
        stamp.writeText(want)
    }

    private fun unzipAsset(asset: String, into: File) {
        val base = into.canonicalPath + File.separator
        context.assets.open(asset).use { input ->
            ZipInputStream(input.buffered()).use { zip ->
                while (true) {
                    val e = zip.nextEntry ?: break
                    val out = File(into, e.name).canonicalFile
                    require(out.path.startsWith(base)) { "voce zip non valida: ${e.name}" }
                    if (e.isDirectory) out.mkdirs() else {
                        out.parentFile?.mkdirs()
                        out.outputStream().use { zip.copyTo(it) }
                    }
                }
            }
        }
    }

    /**
     * A game's OpenRAC install folder ({root} in OpenRAC's actions), persistent across APK
     * updates, laid out like OpenRAC's own Android launcher: every top-level entry of the
     * (re-unpacked per update) bundle is linked in, except `assets/port`, where the setup writes
     * the converted levels, which is a real folder so an update never forces a reinstall.
     * Programs are linked where the desktop layout has them, as upstream's OpenracSetup.kt does:
     * python/bin/python3 and port/build/release/openrac-<id> (the windowless "-cli" library).
     */
    fun ensureOpenRacRoot(gameId: String, bundle: File): File {
        val root = library.engineDir("openrac", gameId)
        bundle.listFiles().orEmpty().forEach { entry ->
            if (entry.name == "assets") return@forEach
            relink(entry, File(root, entry.name))
        }
        val assets = File(root, "assets").apply { if (isSymlink(this)) delete(); mkdirs() }
        File(bundle, "assets").listFiles().orEmpty().forEach { entry ->
            if (entry.name != "port") relink(entry, File(assets, entry.name))
        }
        File(assets, "port").apply { if (isSymlink(this)) delete(); mkdirs() }

        val libs = File(context.applicationInfo.nativeLibraryDir)
        relink(File(libs, "libopenrac-python.so"), File(bundle, "python/bin/python3"))
        libs.listFiles().orEmpty().forEach { lib ->
            Regex("libopenrac-(.+)-cli\\.so").matchEntire(lib.name)?.groupValues?.get(1)?.let { id ->
                relink(lib, File(bundle, "port/build/release/openrac-$id"))
            }
        }
        relink(File(libs, "libopenrac-enhanced-baker.so"), File(bundle, "port/build/release/openrac-enhanced-baker"))
        return root
    }

    /** The environment OpenRAC's tools and game expect on Android (upstream OpenracSetup.environment). */
    fun openRacEnv(bundle: File, root: File): Map<String, String> {
        val libs = context.applicationInfo.nativeLibraryDir
        return mapOf(
            "HOME" to context.filesDir.path,
            "TMPDIR" to context.cacheDir.path,
            "XDG_DATA_HOME" to File(context.filesDir, "share").path,
            "XDG_CONFIG_HOME" to File(context.filesDir, "config").path,
            "OPENRAC_BUNDLED_ROOT" to bundle.path,
            "OPENRAC_GAMES_DIR" to root.parentFile!!.path,
            "OPENRAC_NATIVE_LIBRARY_DIR" to libs,
            "PYTHONHOME" to File(bundle, "python").path,
            "PYTHONDONTWRITEBYTECODE" to "1",
            "LD_LIBRARY_PATH" to libs,
        )
    }

    private fun isSymlink(f: File): Boolean = runCatching {
        java.nio.file.Files.isSymbolicLink(f.toPath())
    }.getOrDefault(false)

    /** Points `link` at `target` (no-op when the target is missing, e.g. an optional library). */
    private fun relink(target: File, link: File) {
        if (!target.exists()) return
        link.parentFile?.mkdirs()
        if (isSymlink(link) || link.isFile) link.delete()
        if (link.isDirectory) return // a real folder of the user's: never replaced
        android.system.Os.symlink(target.path, link.path)
    }

    /**
     * OpenRAC ships as assets/engines/openrac.zip (built by engines/openrac/build_android.sh from
     * upstream's own Android bundle). Unpacked into files/engines/openrac/bundle once per APK
     * version, swapped atomically like upstream's OpenracSetup.kt.
     */
    fun ensureOpenRacBundle(): File {
        val root = File(context.filesDir, "engines/openrac")
        val bundle = File(root, "bundle")
        val stamp = File(root, "bundle.version")
        val want = context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime.toString()
        if (bundle.isDirectory && stamp.exists() && stamp.readText() == want) return bundle
        val fresh = File(root, "bundle.new").apply { deleteRecursively(); mkdirs() }
        unzipAsset("engines/openrac.zip", fresh)
        bundle.deleteRecursively()
        require(fresh.renameTo(bundle)) { "impossibile installare il bundle OpenRAC" }
        stamp.writeText(want)
        return bundle
    }
}
